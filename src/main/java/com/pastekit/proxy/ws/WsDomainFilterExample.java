package com.pastekit.proxy.ws;

import com.alibaba.fastjson2.JSON;
import com.pastekit.proxy.broadcaster.TrafficEventBroadcaster;
import com.pastekit.proxy.ws.dto.WsControlMessage;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.SimpleChannelInboundHandler;
import io.netty.handler.codec.http.websocketx.TextWebSocketFrame;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * WebSocket 消息处理示例
 * 演示如何发送域名过滤指令到服务器
 */
public class WsDomainFilterExample {
    
    private static final Logger logger = LoggerFactory.getLogger(WsDomainFilterExample.class);
    
    /**
     * 构建域名过滤消息
     * @param domains 域名列表，如果为 null 或空则清空过滤
     * @return JSON 格式的消息
     */
    public static String buildDomainFilterMessage(java.util.List<String> domains) {
        WsControlMessage message = new WsControlMessage();
        message.setType("domain");
        
        WsControlMessage.MessageData data = new WsControlMessage.MessageData();
        data.setMsgType("domain");
        data.setDomain(domains);
        
        message.setData(data);
        message.setTimestamp(System.currentTimeMillis());
        
        return JSON.toJSONString(message);
    }
    
    /**
     * 示例：设置域名过滤
     */
    public static void exampleSetDomainFilter(ChannelHandlerContext ctx) {
        java.util.List<String> domains = java.util.Arrays.asList(
            "h.app.coc.10086.cn",
            "wx.10086.cn"
        );
        
        String message = buildDomainFilterMessage(domains);
        logger.info("发送域名过滤消息：{}", message);
        
        ctx.writeAndFlush(new TextWebSocketFrame(message));
    }
    
    /**
     * 示例：清空域名过滤
     */
    public static void exampleClearDomainFilter(ChannelHandlerContext ctx) {
        String message = buildDomainFilterMessage(null);
        logger.info("发送清空域名过滤消息：{}", message);
        
        ctx.writeAndFlush(new TextWebSocketFrame(message));
    }
    
    /**
     * 主方法 - 测试示例
     */
    public static void main(String[] args) {
        // 示例 1：设置域名过滤
        java.util.List<String> domains = java.util.Arrays.asList(
            "h.app.coc.10086.cn",
            "wx.10086.cn",
            "example.com"
        );
        
        String message = buildDomainFilterMessage(domains);
        System.out.println("设置域名过滤消息:");
        System.out.println(message);
        System.out.println();
        
        // 示例 2：清空域名过滤
        String clearMessage = buildDomainFilterMessage(null);
        System.out.println("清空域名过滤消息:");
        System.out.println(clearMessage);
        System.out.println();
        
        // 示例 3：手动构建消息（不使用辅助方法）
        String manualMessage = "{\"type\":\"domain\",\"data\":{\"msgType\":\"domain\",\"domain\":[\"test1.example.com\",\"test2.example.com\"]},\"timestamp\":" + System.currentTimeMillis() + "}";
        System.out.println("手动构建消息:");
        System.out.println(manualMessage);
    }
}
