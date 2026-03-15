package com.pastekit.proxy.ws;

import com.alibaba.fastjson2.JSON;
import com.pastekit.proxy.ws.dto.WsControlMessage;

/**
 * FastJson 域名消息解析测试
 */
public class FastJsonParseTest {
    
    public static void main(String[] args) {
        // 测 试消息：设置域名过滤
        String jsonMessage = "{\"type\":\"domain\",\"data\":{\"msgType\":\"domain\",\"domain\":[\"h.app.coc.10086.cn\",\"wx.10086.cn\"]},\"timestamp\":1773228023901}";
        
        System.out.println("=== 测 试 1: 解析域名过滤消息 ===");
        System.out.println("输入 JSON: " + jsonMessage);
        System.out.println();
        
        try {
            WsControlMessage message = JSON.parseObject(jsonMessage, WsControlMessage.class);
            
            System.out.println("解析成功!");
            System.out.println("  type: " + message.getType());
            System.out.println("  timestamp: " + message.getTimestamp());
            System.out.println("  data.msgType: " + message.getData().getMsgType());
            System.out.println("  data.domain: " + message.getData().getDomain());
            System.out.println();
            
            if ("domain".equals(message.getType()) && 
                "domain".equals(message.getData().getMsgType())) {
                System.out.println("✅ 验 证通过：消息类型正确");
                System.out.println("✅ 域 名列表：" + message.getData().getDomain());
            } else {
                System.out.println("❌ 验 证失败：消息类型不匹配");
            }
        } catch (Exception e) {
            System.out.println("❌ 解析失败：" + e.getMessage());
            e.printStackTrace();
        }
        
        System.out.println();
        System.out.println("=== 测 试 2: 构建域名过滤消息 ===");
        
        // 构 建消息
        WsControlMessage newMessage = new WsControlMessage();
        newMessage.setType("domain");
        
        WsControlMessage.MessageData data = new WsControlMessage.MessageData();
        data.setMsgType("domain");
        data.setDomain(java.util.Arrays.asList("test1.example.com", "test2.example.com"));
        
        newMessage.setData(data);
        newMessage.setTimestamp(System.currentTimeMillis());
        
        String outputJson = JSON.toJSONString(newMessage);
        System.out.println("输出 JSON: " + outputJson);
        System.out.println();
        
        System.out.println("=== 测 试 3: 清空域名过滤 ===");
        String clearJson = "{\"type\":\"domain\",\"data\":{\"msgType\":\"domain\",\"domain\":[]},\"timestamp\":" + System.currentTimeMillis() + "}";
        System.out.println("清空消息：" + clearJson);
        
        WsControlMessage clearMessage = JSON.parseObject(clearJson, WsControlMessage.class);
        System.out.println("domain 列表为空：" + (clearMessage.getData().getDomain() == null || clearMessage.getData().getDomain().isEmpty()));
        
        System.out.println();
        System.out.println("✅ 所 有测试完成!");
    }
}
