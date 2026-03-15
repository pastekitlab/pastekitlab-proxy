package com.pastekit.proxy;

import com.pastekit.proxy.broadcaster.TrafficEventBroadcaster;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 简单的测试类，用于验证 WebSocket 广播功能
 */
public class WebSocketBroadcastTest {
    
   private static final Logger logger= LoggerFactory.getLogger(WebSocketBroadcastTest.class);
    
   public static void main(String[] args) throws Exception {
       logger.info("=== 开始测试 WebSocket 广播功能 ===");
        
        // 1. 获取广播器实例
        TrafficEventBroadcaster broadcaster= TrafficEventBroadcaster.getInstance();
       logger.info("广播器实例已获取");
        
        // 2. 模拟添加一个客户端（实际应该由 WebSocket 连接自动添加）
       logger.info("当前连接数：{}", broadcaster.getConnectedClients());
        
        // 3. 等待 5 秒，观察是否有客户端连接
        Thread.sleep(5000);
        
       logger.info("5 秒后连接数：{}", broadcaster.getConnectedClients());
        
        if (broadcaster.getConnectedClients() == 0) {
           logger.error("❌ 没有客户端连接！请检查：");
           logger.error("  1. WebSocket 客户端是否已启动？");
           logger.error("  2. 客户端是否连接到正确的端口 (8889)？");
           logger.error("  3. 客户端是否成功完成 WebSocket 握手？");
        } else {
           logger.info("✅ 有 {} 个客户端已连接", broadcaster.getConnectedClients());
        }
        
        // 4. 保持运行，观察日志
       logger.info("程序将继续运行 60 秒，观察客户端连接情况...");
        Thread.sleep(60000);
        
       logger.info("=== 测试结束 ===");
        System.exit(0);
    }
}
