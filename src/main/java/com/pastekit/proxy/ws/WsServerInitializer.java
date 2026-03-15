package com.pastekit.proxy.ws;

import io.netty.buffer.Unpooled;
import io.netty.channel.ChannelFutureListener;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.ChannelInitializer;
import io.netty.channel.ChannelPipeline;
import io.netty.channel.socket.SocketChannel;
import io.netty.handler.codec.http.DefaultFullHttpResponse;
import io.netty.handler.codec.http.FullHttpRequest;
import io.netty.handler.codec.http.HttpHeaderNames;
import io.netty.handler.codec.http.HttpObjectAggregator;
import io.netty.handler.codec.http.HttpServerCodec;
import io.netty.handler.codec.http.HttpResponseStatus;
import io.netty.handler.codec.http.HttpVersion;
import io.netty.handler.codec.http.websocketx.WebSocketServerProtocolHandler;
import io.netty.handler.timeout.IdleStateHandler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

/**
 * WebSocket 服务器初始化器
 * 配置 WebSocket Pipeline，处理握手和协议升级
 */
public class WsServerInitializer extends ChannelInitializer<SocketChannel> {
    
    private static final Logger logger = LoggerFactory.getLogger(WsServerInitializer.class);
    
    /**
     * WebSocket 路径
     */
    private static final String WEBSOCKET_PATH = "/ws";
    
    /**
     * 最大 HTTP 内容长度（10MB）
     */
    private static final int MAX_CONTENT_LENGTH = 10 * 1024 * 1024;
    
    @Override
    protected void initChannel(SocketChannel ch) throws Exception {
        ChannelPipeline pipeline = ch.pipeline();
        
        // 1. HTTP 编解码器
        pipeline.addLast(new HttpServerCodec());
        
        // 2. HTTP 内容聚合器
        pipeline.addLast(new HttpObjectAggregator(MAX_CONTENT_LENGTH));
        
        // 3. 空闲状态处理器（心跳检测）
        pipeline.addLast(new IdleStateHandler(60, 0, 0, TimeUnit.SECONDS));
        
        // 4. WebSocket 协议处理器
        pipeline.addLast(new WebSocketServerProtocolHandler(WEBSOCKET_PATH, true));
        
        // 4.5. 调试处理器（诊断 WebSocket 握手后的消息）
        pipeline.addLast(new ChannelInboundHandlerAdapter() {
            @Override
         public void channelRead(ChannelHandlerContext ctx, Object msg) throws Exception {
            logger.info("✅ [DEBUG] WebSocket 协议升级成功！收到消息类型：{}", msg.getClass().getSimpleName());
               ctx.fireChannelRead(msg);
           }
       });
        
        // 5. WebSocket 帧处理器
        pipeline.addLast(new WsFrameHandler());
        
        // 6. 异常处理
        pipeline.addLast(new ChannelInboundHandlerAdapter() {
            @Override
            public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) throws Exception {
                logger.error("WebSocket 服务器异常", cause);
                if (ctx.channel().isActive()) {
                    ctx.close();
                }
            }
        });
        
        logger.debug("WebSocket 通道初始化完成");
    }
}
