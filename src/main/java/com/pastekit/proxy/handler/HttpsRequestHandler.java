package com.pastekit.proxy.handler;

import com.pastekit.proxy.dto.MockDecision;
import com.pastekit.proxy.interceptor.InterceptorChain;
import com.pastekit.proxy.interceptor.TrafficBroadcastInterceptor;
import io.netty.buffer.Unpooled;
import io.netty.channel.*;
import io.netty.handler.codec.http.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

/**
 * HTTPS 请求处理器
 * 读取完整的 HTTP 请求，判断 mock 还是转发
 */
public class HttpsRequestHandler extends SimpleChannelInboundHandler<FullHttpRequest> {
    private static final Logger logger = LoggerFactory.getLogger(HttpsMitmHandler.class);

    private final Channel remoteChannel;
    private final InterceptorChain interceptorChain;


    public HttpsRequestHandler(Channel remoteChannel, InterceptorChain interceptorChain) {
        super(false);  // 禁用自动释放
        this.remoteChannel = remoteChannel;
        this.interceptorChain = interceptorChain;
    }

    @Override
    protected void channelRead0(ChannelHandlerContext ctx, FullHttpRequest request) throws Exception {
        logger.info("=== 收到 HTTPS 请求：{} {}", request.method(), request.uri());

        // 关键：将 request 存储到 Channel 属性中，供 response 阶段使用
        ctx.channel().attr(HttpsMitmHandler.CURRENT_REQUEST).set(request);

        // 生成并存储 requestId，用于全链路追踪
        String requestId = generateRequestId();
        ctx.channel().attr(HttpsMitmHandler.REQUEST_ID).set(requestId);
        request.headers().set("X-Request-ID", requestId);

        // 添加请求时间戳，用于计算延迟
        request.headers().set("X-Request-Timestamp", String.valueOf(System.currentTimeMillis()));

        try {
            // 2. 拦截器处理完成后，判断是否需要 mock
            // 修改：由对端进行 mock 判断并返回 mock 数据
            logger.info("🔍 请求对端进行 mock 判断...");
            MockDecision decision = checkIfShouldMock(request, requestId);

            if (decision.shouldMock() && decision.getMockBody() != null) {
                // 3a. Mock：直接返回响应，不连接远程服务器（使用对端返回的 mock 数据）
                logger.info("🎭 对端返回 Mock 数据，直接返回响应");
                FullHttpResponse mockResponse = generateMockResponse(request, decision.getMockBody());

                // 重要：先创建副本用于拦截器处理，避免原始 buffer 被读取后无法提取
                FullHttpResponse mockResponseForInterceptor = mockResponse.retainedDuplicate();
                
                // 1. 先写入响应到客户端
                ctx.writeAndFlush(mockResponse)
                        .addListener(ChannelFutureListener.CLOSE);
                
                // 2. 使用副本通知拦截器链（仅用于记录日志，不影响响应内容）
                interceptorChain.processResponse(mockResponseForInterceptor, request, requestId);
            } else {
                // 3b. 转发：发送请求到远程服务器
                logger.info("➡️ 转发请求到远程服务器：{}", request.getUri());

                // 移除代理相关的 Header
                request.headers().remove(HttpHeaderNames.PROXY_CONNECTION);
                request.headers().remove(HttpHeaderNames.PROXY_AUTHENTICATE);
                request.headers().remove(HttpHeaderNames.PROXY_AUTHORIZATION);

                // 发送请求到远程服务器
                remoteChannel.writeAndFlush(request.retainedDuplicate())
                        .addListener((ChannelFutureListener) future -> {
                            if (!future.isSuccess()) {
                                logger.error("✗ 发送请求到远程服务器失败：{}",
                                        future.cause().getMessage());
                                ctx.close();
                            } else {
                                logger.info("✓ 请求已发送到远程服务器");
                            }
                        });
            }
        } catch (Exception e) {
            logger.error("处理请求时发生异常", e);
            ctx.close();
        }

    }

    
    /**
     * 判断是否需要 Mock
     * 修改：使用 TrafficBroadcastInterceptor 的 shouldMock 方法，由对端进行 mock 判断并返回 mock 数据
     */
    private MockDecision checkIfShouldMock(FullHttpRequest request, String requestId) {
        // 调用拦截器的 shouldMock 方法，同步等待对端返回判断结果和 mock 数据
        TrafficBroadcastInterceptor broadcastInterceptor = new TrafficBroadcastInterceptor();
        
        logger.info("🔍 同步等待对端 mock 判断：{} {} (requestId: {})", 
            request.method(), request.uri(), requestId);
        
        // 使用拦截器的 shouldMock 方法，同步发送并等待响应（超时 200ms）
       return broadcastInterceptor.shouldMock(request, requestId);
    }

    /**
     * 生成请求的唯一标识
     */
    private String generateRequestId() {
        return System.currentTimeMillis() + "-" + Math.abs(java.util.concurrent.ThreadLocalRandom.current().nextInt());
    }

    /**
     * 生成 Mock 响应
     * @param request HTTP 请求
     * @param mockBody Mock 数据（来自对端）
     */
    private FullHttpResponse generateMockResponse(FullHttpRequest request, String mockBody) {
        // 如果 mockBody 为空，使用默认值
        if (mockBody == null || mockBody.isEmpty()) {
            mockBody = "{\"code\": 200, \"message\": \"Mock Response\", \"data\": null}";
        }
        
        byte[] bytes = mockBody.getBytes(StandardCharsets.UTF_8);

        FullHttpResponse response = new DefaultFullHttpResponse(
                HttpVersion.HTTP_1_1,
                HttpResponseStatus.OK,
                Unpooled.copiedBuffer(bytes)
        );

        response.headers().set(HttpHeaderNames.CONTENT_TYPE, "application/json; charset=UTF-8");
        response.headers().set(HttpHeaderNames.CONTENT_LENGTH, bytes.length);
        response.headers().set(HttpHeaderNames.CONNECTION, HttpHeaderValues.CLOSE);

        logger.info("🎭 Mock 响应已生成：{} bytes", bytes.length);
        return response;
    }

    @Override
    public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) throws Exception {
        logger.error("HTTPS 请求处理器异常", cause);
        ctx.close();
    }
}
