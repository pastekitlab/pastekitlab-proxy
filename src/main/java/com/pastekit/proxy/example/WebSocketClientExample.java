package com.pastekit.proxy.example;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.netty.bootstrap.Bootstrap;
import io.netty.buffer.Unpooled;
import io.netty.channel.*;
import io.netty.channel.nio.NioEventLoopGroup;
import io.netty.channel.socket.SocketChannel;
import io.netty.channel.socket.nio.NioSocketChannel;
import io.netty.handler.codec.http.DefaultFullHttpRequest;
import io.netty.handler.codec.http.HttpClientCodec;
import io.netty.handler.codec.http.HttpHeaderNames;
import io.netty.handler.codec.http.HttpVersion;
import io.netty.handler.codec.http.websocketx.*;
import io.netty.handler.timeout.IdleState;
import io.netty.handler.timeout.IdleStateEvent;
import io.netty.handler.timeout.IdleStateHandler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URI;
import java.util.concurrent.TimeUnit;

/**
 * WebSocket 客户端示例
 * 演示如何连接到代理服务器的 WebSocket 端口并接收流量数据
 */
public class WebSocketClientExample {
    
    private static final Logger logger = LoggerFactory.getLogger(WebSocketClientExample.class);
    
    private final String host;
    private final int port;
    private final String websocketPath;
    
    private Channel channel;
    private EventLoopGroup group;
    
    public WebSocketClientExample(String host, int port) {
        this.host = host;
        this.port = port;
        this.websocketPath = "/ws";
    }
    
    /**
     * 连接到 WebSocket 服务器
     */
    public void connect() throws Exception {
        group = new NioEventLoopGroup();
        
        URI uri = new URI("ws://" + host + ":" + port + websocketPath);
        
        Bootstrap bootstrap = new Bootstrap();
        bootstrap.group(group)
                .channel(NioSocketChannel.class)
                .handler(new ChannelInitializer<SocketChannel>() {
                    @Override
                    protected void initChannel(SocketChannel ch) throws Exception {
                        ChannelPipeline pipeline = ch.pipeline();
                        
                        // HTTP 编解码器
                        pipeline.addLast(new HttpClientCodec());
                        
                        // 空闲状态处理器（心跳）
                        pipeline.addLast(new IdleStateHandler(0, 30, 0, TimeUnit.SECONDS));
                        
                        // WebSocket 协议处理器
                        pipeline.addLast(new WebSocketClientProtocolHandler(
                            WebSocketClientHandshakerFactory.newHandshaker(
                                uri, WebSocketVersion.V13, null, true, null)));
                        
                        // 消息处理器
                        pipeline.addLast(new WsMessageHandler());
                    }
                });
        
        ChannelFuture future = bootstrap.connect(host, port).sync();
        channel = future.channel();
        
        logger.info("已连接到 WebSocket 服务器：ws://{}:{}{}", host, port, websocketPath);
    }
    
    /**
     * 断开连接
     */
    public void disconnect() {
        if (channel != null) {
            channel.close();
        }
        if (group != null) {
            group.shutdownGracefully();
        }
        logger.info("WebSocket 连接已关闭");
    }
    
    /**
     * 发送消息到 WebSocket 服务器
     */
    public void sendMessage(String message) {
        if (channel != null && channel.isActive()) {
            channel.writeAndFlush(new TextWebSocketFrame(message));
        }
    }
    
    /**
     * WebSocket 消息处理器
     */
    private static class WsMessageHandler extends SimpleChannelInboundHandler<TextWebSocketFrame> {
        
        private final ObjectMapper objectMapper = new ObjectMapper();
        
        @Override
        protected void channelRead0(ChannelHandlerContext ctx, TextWebSocketFrame msg) throws Exception {
            String jsonMessage = msg.text();
            logger.info("收到 WebSocket 消息：{}", jsonMessage);
            
            try {
                // 解析流量事件
                JsonNode event = objectMapper.readTree(jsonMessage);
                
                String type = event.has("type") ? event.get("type").asText() : "UNKNOWN";
                String method = event.has("method") ? event.get("method").asText() : "";
                String url = event.has("url") ? event.get("url").asText() : "";
                Integer statusCode = event.has("statusCode") ? event.get("statusCode").intValue() : null;
                
                if ("REQUEST".equals(type)) {
                    logger.info(">>> [请求] {} {}", method, url);
                } else if ("RESPONSE".equals(type)) {
                    logger.info("<<< [响应] HTTP {} - {}", statusCode, url);
                }
                
                // 可以在这里添加更复杂的处理逻辑
                // 例如：将数据发送到 AI 服务进行分析
                
            } catch (Exception e) {
                logger.error("解析消息失败", e);
            }
        }
        
        @Override
        public void channelActive(ChannelHandlerContext ctx) throws Exception {
            logger.info("WebSocket 处理器已激活");
        }
        
        @Override
        public void channelInactive(ChannelHandlerContext ctx) throws Exception {
            logger.info("WebSocket 处理器已断开");
        }
        
        @Override
        public void userEventTriggered(ChannelHandlerContext ctx, Object evt) throws Exception {
            if (evt instanceof IdleStateEvent) {
                IdleStateEvent event = (IdleStateEvent) evt;
                if (event.state() == IdleState.WRITER_IDLE) {
                    // 发送心跳
                    ctx.writeAndFlush(new TextWebSocketFrame("ping"));
                    logger.debug("发送心跳：ping");
                }
            }
        }
        
        @Override
        public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) throws Exception {
            logger.error("WebSocket 客户端异常", cause);
            ctx.close();
        }
    }
    
    /**
     * 主方法 - 测试示例
     */
    public static void main(String[] args) {
        WebSocketClientExample client = new WebSocketClientExample("localhost", 8889);
        
        try {
            client.connect();
            
            // 保持连接，等待接收流量数据
            Thread.sleep(60000); // 运行 1 分钟
            
            // 可以发送指令（如果服务器支持）
            // client.sendMessage("{\"action\": \"ping\"}");
            
        } catch (Exception e) {
            logger.error("WebSocket 客户端错误", e);
        } finally {
            client.disconnect();
        }
    }
}
