package com.pastekit.proxy.handler;

import com.pastekit.proxy.cert.DynamicCertManager;
import com.pastekit.proxy.interceptor.InterceptorChain;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.EventLoopGroup;
import io.netty.channel.SimpleChannelInboundHandler;
import io.netty.handler.codec.http.FullHttpRequest;
import io.netty.handler.codec.http.HttpMethod;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * HTTP/HTTPS 路由处理器
 * 根据请求方法自动路由到对应的处理器，并从 Pipeline 中移除自己
 */
public class ProxyRouterHandler extends SimpleChannelInboundHandler<FullHttpRequest> {
    
    private static final Logger logger = LoggerFactory.getLogger(ProxyRouterHandler.class);
    
    private final DynamicCertManager certManager;
    private final InterceptorChain interceptorChain;
    private final EventLoopGroup clientGroup;

    public ProxyRouterHandler(DynamicCertManager certManager, InterceptorChain interceptorChain, EventLoopGroup clientGroup) {
        super(false);  // 禁用自动释放
        this.certManager = certManager;
        this.interceptorChain = interceptorChain;
        this.clientGroup = clientGroup;
    }

    @Override
    protected void channelRead0(ChannelHandlerContext ctx, FullHttpRequest request) throws Exception {
        logger.info("### ProxyRouterHandler 收到请求：{} {}", request.method().name(), request.uri());

        // 检查是否为 CONNECT 请求（HTTPS）
        if (request.method() == HttpMethod.CONNECT) {
            logger.debug("检测到 HTTPS CONNECT 请求，动态添加 HttpsMitmHandler");
            // 创建新的处理器
            HttpsMitmHandler httpsHandler = new HttpsMitmHandler(certManager, interceptorChain, clientGroup);
            // 从 pipeline 中移除自己
            ctx.pipeline().remove(this);
            // 添加 HTTPS 处理器
            ctx.pipeline().addLast(httpsHandler);
            logger.info("### HttpsMitmHandler 已添加到 pipeline，现在传递请求");
            // 直接调用处理器的方法
            httpsHandler.channelRead0(ctx, request);
        } else {
            logger.info("### 检测到 HTTP {} 请求，动态添加 HttpProxyHandler", request.method().name());
            // 创建新的处理器
            HttpProxyHandler httpHandler = new HttpProxyHandler(interceptorChain, clientGroup);
            // 从 pipeline 中移除自己
            ctx.pipeline().remove(this);
            // 添加 HTTP 处理器
            ctx.pipeline().addLast(httpHandler);
            logger.info("### HttpProxyHandler 已添加到 pipeline，现在传递请求");
            // 直接调用处理器的方法
            httpHandler.channelRead0(ctx, request);
            logger.info("### 请求已处理完成");
        }
    }
    
    @Override
    public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) throws Exception {
        logger.error("代理路由处理器异常", cause);
        ctx.close();
    }
}
