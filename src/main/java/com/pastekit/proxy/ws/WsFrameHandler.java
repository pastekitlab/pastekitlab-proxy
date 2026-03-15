package com.pastekit.proxy.ws;

import com.alibaba.fastjson2.JSON;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.pastekit.proxy.broadcaster.TrafficEventBroadcaster;
import com.pastekit.proxy.dto.TrafficEvent;
import com.pastekit.proxy.ws.dto.WsControlMessage;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.SimpleChannelInboundHandler;
import io.netty.handler.codec.http.websocketx.TextWebSocketFrame;
import io.netty.handler.timeout.IdleState;
import io.netty.handler.timeout.IdleStateEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * WebSocket 帧处理器
 * 处理来自客户端的消息和连接事件
 */
public class WsFrameHandler extends SimpleChannelInboundHandler<TextWebSocketFrame> {
    
    private static final Logger logger = LoggerFactory.getLogger(WsFrameHandler.class);
    
    /**
     * JSON 序列化工具（用于解析 TrafficEvent）
     */
    private final ObjectMapper objectMapper = new ObjectMapper();
    
    /**
     * 空闲超时时间（秒）
     */
    private static final int IDLE_TIMEOUT_SECONDS = 60;
    
    @Override
    public void handlerAdded(ChannelHandlerContext ctx) throws Exception {
        logger.debug("WebSocket 处理器已添加：{}", ctx.channel().id());
    }
    
    @Override
    protected void channelRead0(ChannelHandlerContext ctx, TextWebSocketFrame msg) throws Exception {
        String message = msg.text();
        logger.debug("收到 WebSocket 消息：{}", message);
        
        try {
            // 解析客户端消息
            handleMessage(ctx, message);
        } catch (Exception e) {
            logger.error("处理 WebSocket 消息失败", e);
            // 发送错误响应
            ctx.writeAndFlush(new TextWebSocketFrame("{\"error\": \"Invalid message format\"}"));
        }
    }
    
    /**
     * 处理收到的 TrafficEvent（转发给 WsService）
     */
    private void handleTrafficEvent(TrafficEvent event) {
        // 将收到的事件传递给 WsService 处理
        WsService.getInstance().handleReceivedEvent(event);
    }
    
    /**
     * 处理客户端消息
     * 预留接口用于双向通信
     */
    private void handleMessage(ChannelHandlerContext ctx, String message) {
        try {
            // 先尝试解析为 TrafficEvent（可能是同步响应）
            try {
                // 将 data 对象转换为 JSON 字符串
                TrafficEvent event = objectMapper.readValue(message, TrafficEvent.class);
                if (event != null && event.getType() != null) {
                    // 这是一个 TrafficEvent，转发给 WsService 处理同步响应
                    logger.debug("收到 TrafficEvent 响应：type={}, eventId={}", event.getType(), event.getEventId());
                    handleTrafficEvent(event);
                    return;
                }
            } catch (Exception e) {
                // 不是 TrafficEvent，继续按控制消息处理
                logger.trace("消息不是 TrafficEvent 格式，尝试解析为控制消息",e);
            }
            // 使用 FastJson2 解析控制消息
            WsControlMessage wsMessage = JSON.parseObject(message, WsControlMessage.class);
                
            if (wsMessage == null) {
                logger.warn("收到空消息：{}", message);
                return;
            }
                
            String type = wsMessage.getType();
            logger.info("收到 WebSocket 控制消息，type: {}", type);
                
            // 根据 type 分支处理
            if ("domain".equals(type)) {
                handleDomainMessage(ctx, wsMessage);
            } else {
                logger.debug("收到未知类型的消息：{}", type);
                // 默认回复心跳
                if ("ping".equalsIgnoreCase(message.trim())) {
                    ctx.writeAndFlush(new TextWebSocketFrame("pong"));
                }
            }
        } catch (Exception e) {
            logger.error("解析 WebSocket 消息失败：{}", message, e);
            // 发送错误响应
            ctx.writeAndFlush(new TextWebSocketFrame("{\"error\": \"Invalid message format\"}"));
        }
    }
        
    /**
     * 处理域名类型消息
     * @param ctx Channel 上下文
     * @param message WebSocket 控制消息
     */
    private void handleDomainMessage(ChannelHandlerContext ctx, WsControlMessage message) {
        WsControlMessage.MessageData data = message.getData();
            
        if (data == null) {
            logger.warn("域名消息的 data 字段为空");
            return;
        }
            
        String msgType = data.getMsgType();
            
        if (!"domain".equals(msgType)) {
            logger.warn("消息类型不匹配，期望 domain，实际：{}", msgType);
            return;
        }
            
        java.util.List<String> domains = data.getDomain();
        java.util.List<String> mockUrls = data.getMockUrls();

        if (domains == null || domains.isEmpty()) {
            logger.info("清空域名过滤列表");
            TrafficEventBroadcaster.getInstance().clearDomainFilter();
            ctx.writeAndFlush(new TextWebSocketFrame("{\"status\": \"success\", \"message\": \"Domain filter cleared\"}"));
            return;
        }
            
        // 设置域名过滤列表
        logger.info("收到域名过滤列表，共 {} 个域名：{}", domains.size(), domains);
        TrafficEventBroadcaster.getInstance().setDomainFilter(domains);
        
        // 设置 Mock URL 列表
        if (mockUrls != null && !mockUrls.isEmpty()) {
            logger.info("收到 Mock URL 列表，共 {} 个 URL：{}", mockUrls.size(), mockUrls);
            TrafficEventBroadcaster.getInstance().setMockUrls(mockUrls);
        }

        // 回复确认消息
        String response = String.format(
            "{\"status\": \"success\", \"message\": \"Domain filter updated\", \"count\": %d}",
            domains.size()
        );
        ctx.writeAndFlush(new TextWebSocketFrame(response));
    }
    
    @Override
    public void channelActive(ChannelHandlerContext ctx) throws Exception {
        // 添加到广播器
        TrafficEventBroadcaster.getInstance().addChannel(ctx.channel());
        // 添加到 WsService（用于双向通信和同步响应）
        WsService.getInstance().addChannel(ctx.channel());
        logger.info("WebSocket 客户端活跃：{}", ctx.channel().id());
    }
    
    @Override
    public void channelInactive(ChannelHandlerContext ctx) throws Exception {
        // 从广播器移除
        TrafficEventBroadcaster.getInstance().removeChannel(ctx.channel());
        // 从 WsService 移除（清理待响应消息）
        WsService.getInstance().removeChannel(ctx.channel());
        logger.info("WebSocket 客户端断开：{}", ctx.channel().id());
    }
    
    @Override
    public void userEventTriggered(ChannelHandlerContext ctx, Object evt) throws Exception {
        if (evt instanceof IdleStateEvent) {
            IdleStateEvent event = (IdleStateEvent) evt;
            if (event.state() == IdleState.READER_IDLE) {
                logger.warn("WebSocket 连接空闲超时，关闭：{}", ctx.channel().id());
                ctx.close();
            }
        } else {
            super.userEventTriggered(ctx, evt);
        }
    }
    
    @Override
    public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) throws Exception {
        logger.error("WebSocket 处理器异常：{}", ctx.channel().id(), cause);
        ctx.close();
    }
}
