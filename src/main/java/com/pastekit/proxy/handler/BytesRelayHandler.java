package com.pastekit.proxy.handler;

import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public  class BytesRelayHandler extends ChannelInboundHandlerAdapter {
    private static final Logger logger = LoggerFactory.getLogger(BytesRelayHandler.class);

    private final Channel relayChannel;
    private final String direction;

    public BytesRelayHandler(Channel relayChannel, String direction) {
        this.relayChannel = relayChannel;
        this.direction = direction;
    }

    @Override
    public void channelRead(ChannelHandlerContext ctx, Object msg) {
        try {
            if (relayChannel.isActive()) {
                // 关键修复：Netty 的 writeAndFlush 会自动管理引用计数
                // 我们不应该在 listener 中手动释放，否则会导致重复释放
                relayChannel.writeAndFlush(msg);
            } else {
                logger.debug("转发通道已关闭 [{}]，丢弃数据并释放资源", direction);
                // 通道关闭时立即释放资源
                if (msg instanceof io.netty.util.ReferenceCounted) {
                    ((io.netty.util.ReferenceCounted) msg).release();
                }
                ctx.close();
            }
        } catch (Exception e) {
            logger.error("字节转发异常 [{}]", direction, e);
            // 异常时也要释放资源
            if (msg instanceof io.netty.util.ReferenceCounted) {
                ((io.netty.util.ReferenceCounted) msg).release();
            }
            ctx.close();
        }
    }

    @Override
    public void channelInactive(ChannelHandlerContext ctx) {
        logger.info("通道关闭 [{}]，关闭对端通道", direction);
        if (relayChannel.isActive()) {
            relayChannel.close();
        }
    }

    @Override
    public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) {
        logger.error("字节转发异常 [{}]: {}", direction, cause.getMessage());
        ctx.close();
    }
}
