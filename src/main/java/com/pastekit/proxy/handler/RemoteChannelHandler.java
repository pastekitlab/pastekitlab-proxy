package com.pastekit.proxy.handler;

import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 远程通道处理器
 * 处理与远程服务器的连接，包括 SSL 握手和异常处理
 */
public  class RemoteChannelHandler extends ChannelInboundHandlerAdapter {
    private static final Logger logger = LoggerFactory.getLogger(HttpsMitmHandler.class);

    private final ChannelHandlerContext clientCtx;

    public RemoteChannelHandler(ChannelHandlerContext clientCtx) {
        this.clientCtx = clientCtx;
    }

    @Override
    public void channelActive(ChannelHandlerContext ctx) {
        logger.debug("远程通道已激活");
        try {
            super.channelActive(ctx);
        } catch (Exception e) {
            logger.error("通道激活异常", e);
        }
    }

    @Override
    public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) {
        logger.error("远程通道异常：{}", cause.getMessage());
        if (clientCtx.channel().isActive()) {
            clientCtx.close();
        }
        ctx.close();
    }
}

