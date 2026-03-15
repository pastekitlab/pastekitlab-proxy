package com.pastekit.proxy.ws;

import com.pastekit.proxy.dto.TrafficEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Optional;

/**
 * WsService 使用示例
 */
public class WsServiceExample {
    
    private static final Logger logger = LoggerFactory.getLogger(WsServiceExample.class);
    
    public static void main(String[] args) {
        WsService wsService = WsService.getInstance();
        
        // 示例 1：异步发送（不等待响应）
        sendAsyncExample(wsService);
        
        // 示例 2：同步发送（等待响应，超时 200ms）
        sendSyncExample(wsService);
        
        // 示例 3：自定义超时时间的同步发送
        sendSyncWithTimeoutExample(wsService);
    }
    
    /**
     * 示例 1：异步发送 TrafficEvent
     */
    private static void sendAsyncExample(WsService wsService) {
        TrafficEvent event = TrafficEvent.builder()
            .type(TrafficEvent.EventType.REQUEST)
            .method("GET")
            .url("https://api.example.com/test")
            .build();
        
        // 异步发送，不等待响应
        wsService.sendAsync(event).thenAccept(success -> {
            if (success) {
                logger.info("异步发送成功");
            } else {
                logger.warn("异步发送失败");
            }
        });
        
        logger.info("异步发送完成，继续执行其他任务...");
    }
    
    /**
     * 示例 2：同步发送 TrafficEvent（等待响应）
     */
    private static void sendSyncExample(WsService wsService) {
        TrafficEvent event = TrafficEvent.builder()
            .type(TrafficEvent.EventType.REQUEST)
            .method("POST")
            .url("https://api.example.com/sync-test")
            .build();
        
        // 同步发送，等待相同 eventId 的响应，超时 200ms
        Optional<TrafficEvent> response = wsService.sendSync(event);
        
        if (response.isPresent()) {
            logger.info("收到同步响应：{}", response.get());
        } else {
            logger.warn("未收到响应（超时或发送失败）");
        }
    }
    
    /**
     * 示例 3：自定义超时时间的同步发送
     */
    private static void sendSyncWithTimeoutExample(WsService wsService) {
        TrafficEvent event = TrafficEvent.builder()
            .type(TrafficEvent.EventType.RESPONSE)
            .statusCode(200)
            .url("https://api.example.com/custom-timeout")
            .build();
        
        // 同步发送，自定义超时时间 500ms
        Optional<TrafficEvent> response = wsService.sendSync(event, 500L);
        
        if (response.isPresent()) {
            logger.info("收到响应（自定义超时）: {}", response.get());
        } else {
            logger.warn("未收到响应（自定义超时）");
        }
    }
}
