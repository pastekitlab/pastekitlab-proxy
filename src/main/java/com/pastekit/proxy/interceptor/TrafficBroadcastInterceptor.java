package com.pastekit.proxy.interceptor;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.pastekit.proxy.broadcaster.TrafficEventBroadcaster;
import com.pastekit.proxy.dto.MockDecision;
import com.pastekit.proxy.dto.TrafficEvent;
import com.pastekit.proxy.ws.WsService;
import io.netty.buffer.ByteBuf;
import io.netty.handler.codec.http.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

/**
 * 流量广播拦截器
 * 将拦截到的 HTTP 请求和响应通过 WebSocket 广播给所有连接的客户端
 * 支持 Request-Response 配对和 requestId 关联
 */
public class TrafficBroadcastInterceptor implements PairInterceptor {
    
    private static final Logger logger = LoggerFactory.getLogger(TrafficBroadcastInterceptor.class);
    
    private final TrafficEventBroadcaster broadcaster;
    private final ObjectMapper objectMapper;
    
    /**
     * 最大 Body 长度（1MB），超过则截断或 Base64 编码
     */
    private static final int MAX_BODY_LENGTH = 1024 * 1024;
    
    public TrafficBroadcastInterceptor() {
        this.broadcaster = TrafficEventBroadcaster.getInstance();
        this.objectMapper = new ObjectMapper();
        logger.info("流量广播拦截器初始化完成");
    }
    
    @Override
    public CompletableFuture<Void> onRequest(FullHttpRequest request, String requestId) {
        return CompletableFuture.runAsync(() -> {
            try {
                TrafficEvent event = convertRequestToEvent(request, requestId);
                broadcaster.broadcast(event);
                logger.debug("广播请求事件：{} {} (requestId: {})", event.getMethod(), event.getUrl(), requestId);
            } catch (Exception e) {
                logger.error("广播请求时发生异常", e);
            }
        });
    }
    
    /**
     * 兼容旧版本的单参数方法（不被调用，仅用于满足接口）
     */
    @Override
    public CompletableFuture<Void> onRequest(FullHttpRequest request) {
        return onRequest(request, null);
    }
    
    @Override
    public CompletableFuture<Void> onResponse(FullHttpResponse response, FullHttpRequest request, String requestId) {
        return CompletableFuture.runAsync(() -> {
            try {
                // 计算延迟时间
                Long latency = null;
                if (request != null) {
                    // 尝试从 request 头中获取时间戳
                    String requestTimeStr = request.headers().get("X-Request-Timestamp");
                    if (requestTimeStr != null) {
                        try {
                            long requestTime = Long.parseLong(requestTimeStr);
                            latency = System.currentTimeMillis() - requestTime;
                        } catch (NumberFormatException e) {
                            // Ignore
                        }
                    }
                }
                
                TrafficEvent event = convertResponseToEvent(response, request, requestId, latency);
                broadcaster.broadcast(event);
                logger.debug("广播响应事件：{} {} (requestId: {}, latency: {} ms)", 
                    event.getStatusCode(), event.getUrl(), requestId, latency);
            } catch (Exception e) {
                logger.error("广播响应时发生异常", e);
            }
        });
    }
    
    /**
     * 兼容旧版本的单参数方法（不被调用，仅用于满足接口）
     */
    @Override
    public CompletableFuture<Void> onResponse(FullHttpResponse response) {
        return onResponse(response, null, null);
    }
    
    /**
     * 兼容旧版本的双参数方法（不被调用，仅用于满足接口）
     */
    @Override
    public CompletableFuture<Void> onResponse(FullHttpResponse response, FullHttpRequest request) {
        return onResponse(response, request, null);
    }


    @Override
    public MockDecision shouldMock(FullHttpRequest request, String requestId) {
        return shouldMockWithBody(request,requestId);
    }

    public MockDecision shouldMockWithBody(FullHttpRequest request, String requestId) {
        // 首先检查 URL 是否需要进行 Mock 判断
        String url = extractUrl(request);
        if (!broadcaster.shouldCheckMock(url)) {
            logger.debug("URL 不在 Mock 列表中，跳过 Mock 判断：{}", url);
            return new MockDecision(false, null);
        }
        
        try {
            // 转换为 TrafficEvent
            TrafficEvent requestEvent = convertRequestToEvent(request, requestId);
            
            // 设置类型为 MOCK，表明这是一个 mock 询问
            requestEvent.setType(TrafficEvent.EventType.MOCK);
            
            // 关键：使用 requestId 作为 eventId，这样客户端回复相同的 requestId 就能匹配
            requestEvent.setEventId(requestId);
            
            logger.info("🔍 同步发送 mock 询问，等待对端判断：{} {} (requestId: {})", 
                requestEvent.getMethod(), requestEvent.getUrl(), requestId);
            
            // 使用 WsService 同步发送并等待响应（超时 200ms）
            Optional<TrafficEvent> responseOpt = WsService.getInstance().sendSync(requestEvent);
            
            if (responseOpt.isPresent()) {
                TrafficEvent responseEvent = responseOpt.get();
                logger.info("✅ 收到 mock 判断响应：{} {} (eventId: {})", 
                    responseEvent.getType(), responseEvent.getUrl(), responseEvent.getEventId());
                
                // 直接检查 responseBody 是否存在且不为空
                String responseBody = responseEvent.getResponseBody();
                
                if (responseBody != null && !responseBody.isEmpty()) {
                    logger.info("🎭 对端返回 Mock 数据，responseBody 长度：{}", responseBody.length());
                    return new MockDecision(true, responseBody);
                } else {
                    logger.debug("ℹ️ 对端判断不需要 Mock（responseBody 为空）");
                    return new MockDecision(false, null);
                }
            } else {
                logger.warn("⚠️ 未收到 mock 判断响应（超时或无客户端响应）: {} {}", 
                    requestEvent.getMethod(), requestEvent.getUrl());
                return new MockDecision(false, null);
            }
            
        } catch (Exception e) {
            logger.error("mock 判断时发生异常", e);
            return new MockDecision(false, null);
        }
    }
    
    /**
     * 将 HTTP 请求转换为 TrafficEvent
     */
    private TrafficEvent convertRequestToEvent(FullHttpRequest request, String requestId) {
        TrafficEvent.Builder builder = TrafficEvent.builder()
                .type(TrafficEvent.EventType.REQUEST)
                .direction(TrafficEvent.Direction.INBOUND)
                .method(request.method().name())
                .url(extractUrl(request))
                .timestamp(System.currentTimeMillis())
                .requestId(requestId);
        
        // 添加时间戳头，用于计算延迟
        String timestamp = String.valueOf(System.currentTimeMillis());
        
        // 提取 Request Headers
        for (String name : request.headers().names()) {
            builder.requestHeader(name, request.headers().get(name));
        }
        
        // 确保 X-Request-ID 和 X-Request-Timestamp 在 headers 中
        if (requestId != null && !requestId.isEmpty()) {
            builder.requestHeader("X-Request-ID", requestId);
        }
        builder.requestHeader("X-Request-Timestamp", timestamp);
        
        // 提取 Request Body（处理大文件）
        String contentType = request.headers().get(HttpHeaderNames.CONTENT_TYPE);
        String body = extractBody(request.content(), contentType, request);
        builder.requestBody(body);
        
        if (body != null && body.contains("[TRUNCATED]")) {
            builder.truncated(true);
            builder.originalContentLength((long) request.content().readableBytes());
        }
        
        builder.contentType(contentType);
        logger.debug("广播请求事件：{} {} (requestId: {})", builder.build().getMethod(), builder.build().getUrl(), requestId);
        return builder.build();
    }
    
    /**
     * 将 HTTP 响应转换为 TrafficEvent
     */
    private TrafficEvent convertResponseToEvent(FullHttpResponse response, FullHttpRequest request, String requestId, Long latency) {
        TrafficEvent.Builder builder = TrafficEvent.builder()
                .type(TrafficEvent.EventType.RESPONSE)
                .direction(TrafficEvent.Direction.OUTBOUND)
                .statusCode(response.status().code())
                .timestamp(System.currentTimeMillis())
                .requestId(requestId);
        
        // 添加延迟时间
        if (latency != null) {
            builder.latency(latency);
        }
        
        // 提取 Response Headers
        for (String name : response.headers().names()) {
            builder.responseHeader(name, response.headers().get(name));
        }
        
        // 确保 X-Request-ID 在 responseHeaders 中
        if (requestId != null && !requestId.isEmpty()) {
            builder.responseHeader("X-Request-ID", requestId);
        }
        
        // 提取 Request Headers 和 URL（如果有关联的 request）
        if (request != null) {
            // 设置 URL
            builder.url(extractUrl(request));
            builder.method(request.method().name());
            
            // 提取 Request Headers
            for (String name : request.headers().names()) {
                builder.requestHeader(name, request.headers().get(name));
            }
            
            // 确保 X-Request-ID 和 X-Request-Timestamp 在 requestHeaders 中
            if (requestId != null && !requestId.isEmpty()) {
                builder.requestHeader("X-Request-ID", requestId);
            }
            String requestTimestamp = request.headers().get("X-Request-Timestamp");
            if (requestTimestamp != null) {
                builder.requestHeader("X-Request-Timestamp", requestTimestamp);
            }
            
            // 提取 Request Body
            String requestContentType = request.headers().get(HttpHeaderNames.CONTENT_TYPE);
            String requestBody = extractBody(request.content(), requestContentType, request);
            builder.requestBody(requestBody);
        }
        
        // 提取 Response Body（处理大文件）
        String contentType = response.headers().get(HttpHeaderNames.CONTENT_TYPE);
        String body = extractBody(response.content(), contentType, response);
        builder.responseBody(body);
        
        if (body != null && body.contains("[TRUNCATED]")) {
            builder.truncated(true);
            builder.originalContentLength((long) response.content().readableBytes());
        }
        
        builder.contentType(contentType);
        
        return builder.build();
    }
    
    /**
     * 提取并处理 Body 内容
     */
    private String extractBody(ByteBuf content, String contentType, FullHttpMessage httpMessage) {
        if (content == null) {
            logger.debug("Body content 为 null");
            return null;
        }
        
        int readableBytes = content.readableBytes();
        logger.debug("提取 Body: readableBytes={}, contentType={}", readableBytes, contentType);
        
        if (readableBytes == 0) {
            logger.warn("Body content 为空，readableBytes=0，可能已被读取");
            return null;
        }
        
        // 重要：使用 retainedDuplicate() 创建副本，不影响原始 ByteBuf 的读指针
        // 这样即使原始 buffer 被读取过，我们也能提取到数据
        ByteBuf contentCopy = content.retainedDuplicate();
        try {
            byte[] bytes = new byte[contentCopy.readableBytes()];
            contentCopy.readBytes(bytes);
        
            // 判断是否为二进制内容
            boolean isBinary = isBinaryContentType(contentType);
            
            if (isBinary) {
                // 二进制内容进行 Base64 编码
                String base64Body = Base64.getEncoder().encodeToString(bytes);
                if (base64Body.length() > MAX_BODY_LENGTH) {
                    return base64Body.substring(0, MAX_BODY_LENGTH) + "\n[TRUNCATED]";
                }
                return base64Body;
            } else {
                // 文本内容，先检查是否有 Content-Encoding
                String contentEncoding = null;
                if (httpMessage != null) {
                    contentEncoding = httpMessage.headers().get(HttpHeaderNames.CONTENT_ENCODING);
                }
                
                // 如果内容被压缩，尝试解压
                if ("gzip".equalsIgnoreCase(contentEncoding) || "x-gzip".equalsIgnoreCase(contentEncoding)) {
                    try {
                        bytes = decompressGzip(bytes);
                    } catch (Exception e) {
                        logger.warn("Gzip 解压失败，使用原始数据：{}", e.getMessage());
                    }
                } else if ("deflate".equalsIgnoreCase(contentEncoding)) {
                    try {
                        bytes = decompressDeflate(bytes);
                    } catch (Exception e) {
                        logger.warn("Deflate 解压失败，使用原始数据：{}", e.getMessage());
                    }
                }
                
                // 检测字符集
                Charset charset = detectCharset(contentType);
                String textBody = new String(bytes, charset);
                
                if (textBody.length() > MAX_BODY_LENGTH) {
                    return textBody.substring(0, MAX_BODY_LENGTH) + "\n[TRUNCATED]";
                }
                return textBody;
            }
        } finally {
            // 释放副本的引用
            contentCopy.release();
        }
    }
    
    /**
     * 解压 Gzip 数据
     */
    private byte[] decompressGzip(byte[] compressed) throws Exception {
        try (java.io.ByteArrayInputStream bais = new java.io.ByteArrayInputStream(compressed);
             java.util.zip.GZIPInputStream gzis = new java.util.zip.GZIPInputStream(bais);
             java.io.ByteArrayOutputStream baos = new java.io.ByteArrayOutputStream()) {
            
            byte[] buffer = new byte[1024];
            int len;
            while ((len = gzis.read(buffer)) != -1) {
                baos.write(buffer, 0, len);
            }
            return baos.toByteArray();
        }
    }
    
    /**
     * 解压 Deflate 数据
     */
    private byte[] decompressDeflate(byte[] compressed) throws Exception {
        try (java.io.ByteArrayInputStream bais = new java.io.ByteArrayInputStream(compressed);
             java.util.zip.InflaterInputStream iis = new java.util.zip.InflaterInputStream(bais);
             java.io.ByteArrayOutputStream baos = new java.io.ByteArrayOutputStream()) {
            
            byte[] buffer = new byte[1024];
            int len;
            while ((len = iis.read(buffer)) != -1) {
                baos.write(buffer, 0, len);
            }
            return baos.toByteArray();
        }
    }
    
    /**
     * 判断是否为二进制内容类型
     */
    private boolean isBinaryContentType(String contentType) {
        if (contentType == null) {
            return false;
        }
        
        return contentType.contains("image/") ||
               contentType.contains("video/") ||
               contentType.contains("audio/") ||
               contentType.contains("application/octet-stream") ||
               contentType.contains("font/") ||
               contentType.contains("application/pdf") ||
               contentType.contains("application/zip") ||
               contentType.contains("application/x-");
    }
    
    /**
     * 检测字符集
     */
    private Charset detectCharset(String contentType) {
        if (contentType != null && contentType.contains("charset=")) {
            String[] parts = contentType.split("charset=");
            if (parts.length > 1) {
                String charsetName = parts[1].trim().replace("\"", "").replace("'", "");
                try {
                    return Charset.forName(charsetName);
                } catch (Exception e) {
                    // Ignore
                }
            }
        }
        return StandardCharsets.UTF_8;
    }
    
    /**
     * 从请求中提取完整 URL
     */
    private String extractUrl(FullHttpRequest request) {
        String host = request.headers().get(HttpHeaderNames.HOST);
        String uri = request.uri();
        
        // 如果 URI 已经是完整 URL，直接返回
        if (uri.startsWith("http://") || uri.startsWith("https://")) {
            return uri;
        }
        
        // 处理 CONNECT 请求（HTTPS 隧道）
        if (request.method() == HttpMethod.CONNECT) {
            return "https://" + uri;
        }

        if (host != null) {
            // 判断是否为 HTTPS
            // 方案1：检查 Referer 头是否为 HTTPS
            String scheme = "http";
            String referer = request.headers().get(HttpHeaderNames.REFERER);
            if (referer != null && referer.startsWith("https://")) {
                scheme = "https";
            }

            // 方案2：检查 X-Forwarded-Proto 头（某些代理会设置此头）
            String forwardedProto = request.headers().get("X-Forwarded-Proto");
            if (forwardedProto != null) {
                scheme = forwardedProto.toLowerCase();
            }

            // 方案3：从 Channel 属性中检查是否在 HTTPS 隧道中
            // 这个需要在请求处理时通过上下文传递

            return scheme + "://" + host + uri;
        }
        
        return uri;
    }
}
