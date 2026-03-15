package com.pastekit.proxy.ws;

import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.handler.codec.http.FullHttpRequest;
import io.netty.handler.codec.http.HttpResponseStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * WebSocket HTTP 升级处理器
 * 处理 WebSocket 握手前的 HTTP 请求
 */
public class WsHttpUpgradeHandler extends ChannelInboundHandlerAdapter {
    
    private static final Logger logger = LoggerFactory.getLogger(WsHttpUpgradeHandler.class);
    
    @Override
    public void channelRead(ChannelHandlerContext ctx, Object msg) throws Exception {
        if (msg instanceof FullHttpRequest) {
            FullHttpRequest request = (FullHttpRequest) msg;
            
            logger.debug("收到 WebSocket 升级请求：{} {}", request.method(), request.uri());
            
            // 如果不是 WebSocket 升级请求，传递给下一个处理器
            if (!isWebSocketUpgradeRequest(request)) {
                ctx.fireChannelRead(msg);
                return;
            }
            
            // 记录日志
            logger.info("WebSocket 升级请求：{}", request.headers().get("Host"));
        } else {
            ctx.fireChannelRead(msg);
        }
    }
    
    /**
     * 判断是否为 WebSocket 升级请求
     */
    private boolean isWebSocketUpgradeRequest(FullHttpRequest request) {
        String upgrade = request.headers().get("Upgrade");
        String connection = request.headers().get("Connection");
        
        return "websocket".equalsIgnoreCase(upgrade) ||
               (connection != null && connection.toLowerCase().contains("upgrade"));
    }
    
    @Override
    public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) throws Exception {
        logger.error("WebSocket 升级处理异常", cause);
        ctx.close();
    }
}
