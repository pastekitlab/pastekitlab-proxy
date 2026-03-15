package com.pastekit.proxy.handler;

import com.pastekit.proxy.cert.DynamicCertManager;
import com.pastekit.proxy.interceptor.InterceptorChain;
import io.netty.bootstrap.Bootstrap;
import io.netty.buffer.Unpooled;
import io.netty.channel.*;
import io.netty.handler.codec.http.*;
import io.netty.handler.timeout.IdleStateEvent;
import io.netty.handler.timeout.IdleStateHandler;
import io.netty.util.CharsetUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

/**
 * HTTP 代理处理器
 * 处理普通 HTTP 请求的转发
 */
public class HttpProxyHandler extends SimpleChannelInboundHandler<FullHttpRequest> {

    private static final Logger logger = LoggerFactory.getLogger(HttpProxyHandler.class);

    private final InterceptorChain interceptorChain;
    private final EventLoopGroup clientGroup;
    private Channel outboundChannel;

    public HttpProxyHandler(InterceptorChain interceptorChain, EventLoopGroup clientGroup) {
        super(false);
        this.interceptorChain = interceptorChain;
        this.clientGroup = clientGroup;
        logger.info("### HttpProxyHandler 实例化完成");
    }

    @Override
    public void channelRegistered(ChannelHandlerContext ctx) throws Exception {
        logger.info("### HttpProxyHandler 已注册到 channel");
        super.channelRegistered(ctx);
    }

    @Override
    protected void channelRead0(ChannelHandlerContext ctx, FullHttpRequest request) throws Exception {
        String uri = request.uri();
        String methodStr = request.method().name();

        logger.debug("收到 HTTP 请求：{} {}", methodStr, uri);
        logger.info("=== 开始处理 HTTP 请求：{} {}", methodStr, uri);

        // 检查请求是否有效
        if (!request.decoderResult().isSuccess()) {
            logger.warn("HTTP 请求解码失败");
            sendErrorResponse(ctx, HttpResponseStatus.BAD_REQUEST);
            return;
        }

        String host = extractHost(request);
        int port = extractPort(request);

        logger.info("=== 提取主机信息：{}:{}", host, port);

        if (host == null) {
            logger.error("无法提取 Host 头");
            sendErrorResponse(ctx, HttpResponseStatus.BAD_REQUEST);
            return;
        }

        // 调用拦截器链处理请求（但不等待其完成，直接转发）
        logger.info("=== 开始调用拦截器链");
        
        // 生成 requestId（如果还没有）
        String requestId = request.headers().get("X-Request-ID");
        if (requestId == null || requestId.isEmpty()) {
            requestId = generateRequestId();
            request.headers().set("X-Request-ID", requestId);
        }
        
        // 添加请求时间戳，用于计算延迟
        request.headers().set("X-Request-Timestamp", String.valueOf(System.currentTimeMillis()));
        
        interceptorChain.processRequest(request, requestId).thenRun(() -> {
            logger.info("=== 拦截器链处理完成");
        }).exceptionally(ex -> {
            logger.error("=== 拦截器链处理失败", ex);
            return null;
        });

        // 立即连接到远程服务器，不等待拦截器完成
        logger.info("=== 立即开始连接到远程服务器");
        connectToRemote(ctx, request, host, port);
    }

    /**
     * 从请求中提取主机名
     */
    private String extractHost(FullHttpRequest request) {
        String hostHeader = request.headers().get(HttpHeaderNames.HOST);
        if (hostHeader != null) {
            int colonIndex = hostHeader.indexOf(':');
            return colonIndex > 0 ? hostHeader.substring(0, colonIndex) : hostHeader;
        }

        // 尝试从 URI 中提取
        String uri = request.uri();
        if (uri.startsWith("http://") || uri.startsWith("https://")) {
            try {
                java.net.URI parsedUri = new java.net.URI(uri);
                return parsedUri.getHost();
            } catch (Exception e) {
                logger.error("解析 URI 失败：{}", uri, e);
            }
        }

        return null;
    }

    /**
     * 将绝对 URI 转换为相对路径
     */
    private String convertAbsoluteToRelativeUri(String uri) {
        if (uri.startsWith("http://") || uri.startsWith("https://")) {
            try {
                java.net.URI parsedUri = new java.net.URI(uri);
                String path = parsedUri.getPath();
                String query = parsedUri.getQuery();

                if (path == null || path.isEmpty()) {
                    path = "/";
                }

                if (query != null && !query.isEmpty()) {
                    return path + "?" + query;
                }

                return path;
            } catch (Exception e) {
                logger.error("转换 URI 失败：{}", uri, e);
                return uri;
            }
        }

        // 如果已经是相对路径，直接返回
        return uri;
    }

    /**
     * 从请求中提取端口
     */
    private int extractPort(FullHttpRequest request) {
        String hostHeader = request.headers().get(HttpHeaderNames.HOST);
        if (hostHeader != null) {
            int colonIndex = hostHeader.indexOf(':');
            if (colonIndex > 0 && colonIndex < hostHeader.length() - 1) {
                try {
                    return Integer.parseInt(hostHeader.substring(colonIndex + 1));
                } catch (NumberFormatException e) {
                    return 80;
                }
            }
        }
        return 80;
    }
    
    /**
     * 生成请求的唯一标识
     */
    private String generateRequestId() {
        return System.currentTimeMillis() + "-" + Math.abs(java.util.concurrent.ThreadLocalRandom.current().nextInt());
    }

    /**
     * 连接到远程服务器
     */
    private void connectToRemote(ChannelHandlerContext ctx, FullHttpRequest request,
                                 String host, int port) {
        Bootstrap bootstrap = new Bootstrap();
        bootstrap.group(clientGroup)
                .channel(ctx.channel().getClass())
                .handler(new ChannelInitializer<Channel>() {
                    @Override
                    protected void initChannel(Channel ch) throws Exception {
                        ch.pipeline().addLast(new HttpClientCodec());
                        ch.pipeline().addLast(new HttpContentDecompressor());
                        ch.pipeline().addLast(new HttpObjectAggregator(Integer.MAX_VALUE));
                        ch.pipeline().addLast(new IdleStateHandler(30, 0, 0, TimeUnit.SECONDS));
                        ch.pipeline().addLast(new RemoteChannelHandler(ctx, interceptorChain));
                    }
                })
                .option(ChannelOption.SO_KEEPALIVE, true)
                .option(ChannelOption.TCP_NODELAY, true)
                .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, 10000);

        logger.info("开始连接到远程服务器：{}:{}", host, port);
        ChannelFuture connectFuture = bootstrap.connect(host, port);
        connectFuture.addListener((ChannelFutureListener) future -> {
            if (future.isSuccess()) {
                outboundChannel = future.channel();
                logger.info("✓ 已连接到远程服务器：{}:{}", host, port);

                // 移除代理相关的 Header
                request.headers().remove(HttpHeaderNames.PROXY_CONNECTION);
                request.headers().remove(HttpHeaderNames.PROXY_AUTHENTICATE);
                request.headers().remove(HttpHeaderNames.PROXY_AUTHORIZATION);

                // 将绝对 URI 转换为相对路径（HTTP 代理标准）
                String originalUri = request.uri();
                String relativePath = convertAbsoluteToRelativeUri(originalUri);
                request.setUri(relativePath);

                logger.debug("URI 转换：{} -> {}", originalUri, relativePath);

                // 发送请求到远程服务器
                logger.info("发送请求到远程服务器");
                outboundChannel.writeAndFlush(request).addListener((ChannelFutureListener) writeFuture -> {
                    if (!writeFuture.isSuccess()) {
                        logger.error("✗ 发送请求到远程服务器失败：{}", writeFuture.cause().getMessage());
                        ctx.close();
                    } else {
                        logger.info("✓ 请求已发送到远程服务器");
                    }
                });
            } else {
                logger.error("✗ 连接远程服务器失败：{}:{} - {}", host, port, future.cause().getMessage());
                sendErrorResponse(ctx, HttpResponseStatus.BAD_GATEWAY);
            }
        });
    }

    /**
     * 发送错误响应
     */
    private void sendErrorResponse(ChannelHandlerContext ctx, HttpResponseStatus status) {
        byte[] bytes = status.toString().getBytes(StandardCharsets.UTF_8);
        FullHttpResponse response = new DefaultFullHttpResponse(
                HttpVersion.HTTP_1_1, status, Unpooled.copiedBuffer(bytes));
        response.headers().set(HttpHeaderNames.CONTENT_TYPE, "text/plain; charset=UTF-8");
        response.headers().set(HttpHeaderNames.CONTENT_LENGTH, response.content().readableBytes());
        ctx.writeAndFlush(response).addListener(ChannelFutureListener.CLOSE);
    }

    @Override
    public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) throws Exception {
        logger.error("HTTP 代理处理器异常", cause);
        if (outboundChannel != null && outboundChannel.isActive()) {
            outboundChannel.close();
        }
        ctx.close();
    }

    @Override
    public void userEventTriggered(ChannelHandlerContext ctx, Object evt) throws Exception {
        if (evt instanceof IdleStateEvent) {
            logger.warn("连接空闲超时，关闭连接");
            ctx.close();
        } else {
            super.userEventTriggered(ctx, evt);
        }
    }

    /**
     * 远程通道处理器（处理来自远程服务器的响应）
     */
    private static class RemoteChannelHandler extends SimpleChannelInboundHandler<FullHttpResponse> {

        private final ChannelHandlerContext clientCtx;
        private final InterceptorChain interceptorChain;

        public RemoteChannelHandler(ChannelHandlerContext clientCtx, InterceptorChain interceptorChain) {
            super(false);
            this.clientCtx = clientCtx;
            this.interceptorChain = interceptorChain;
        }

        @Override
        protected void channelRead0(ChannelHandlerContext ctx, FullHttpResponse response) throws Exception {
            logger.debug("收到远程服务器响应：{} {} ({} bytes)",
                    response.status().code(), response.status().reasonPhrase(), response.content().readableBytes());

            // 调用拦截器链处理响应
            // 确保 Content-Length 正确
            response.headers().remove(HttpHeaderNames.TRANSFER_ENCODING);
            response.headers().set(HttpHeaderNames.CONTENT_LENGTH, response.content().readableBytes());

            // 检查客户端通道是否仍然活跃
            if (!clientCtx.channel().isActive()) {
                logger.warn("客户端通道已关闭，丢弃响应");
                return;
            }

            // 发送响应到客户端
            clientCtx.writeAndFlush(response).addListener((ChannelFutureListener) future -> {
                if (!future.isSuccess()) {
                    logger.error("发送响应到客户端失败：{}", future.cause().getMessage());
                    ctx.close();
                } else {
                    logger.debug("成功发送响应到客户端");
                }
            });

        }

        @Override
        public void channelInactive(ChannelHandlerContext ctx) throws Exception {
            if (clientCtx.channel().isActive()) {
                clientCtx.close();
            }
            super.channelInactive(ctx);
        }

        @Override
        public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) throws Exception {
            logger.error("远程通道处理器异常", cause);
            ctx.close();
        }
    }
}
