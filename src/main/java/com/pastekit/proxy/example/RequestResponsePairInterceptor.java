package com.pastekit.proxy.example;

import com.pastekit.proxy.interceptor.PairInterceptor;
import io.netty.handler.codec.http.FullHttpRequest;
import io.netty.handler.codec.http.FullHttpResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * Request-Response 配对拦截器示例
 * 演示如何关联请求和响应，计算延迟时间等
 */
public class RequestResponsePairInterceptor implements PairInterceptor {
    
   private static final Logger logger = LoggerFactory.getLogger(RequestResponsePairInterceptor.class);
    
    /**
     * 用于存储请求的开始时间（如果需要跨 Channel 关联）
     * Key: 请求的唯一标识（可以是 requestId、URL+Method 等）
     * Value: 开始时间戳
     */
   private final ConcurrentHashMap<String, Long> requestTimestamps = new ConcurrentHashMap<>();
    
    @Override
    public CompletableFuture<Void> onRequest(FullHttpRequest request) {
        return CompletableFuture.runAsync(() -> {
            try {
                // 1. 记录请求时间戳
                long timestamp = System.currentTimeMillis();
                String requestId = generateRequestId(request);
                requestTimestamps.put(requestId, timestamp);
                
                // 2. 将 requestId 添加到请求头中（可选，用于追踪）
                request.headers().set("X-Request-ID", requestId);
                
                // 3. 在 Channel 属性中存储 requestId（如果需要在 response 中使用）
                // 注意：这里无法直接访问 Channel，需要通过上下文传递
                
                logger.info("📝 收到请求 [{}]: {} {} (timestamp: {})", 
                    requestId, request.method(), request.uri(), timestamp);
                    
            } catch (Exception e) {
                logger.error("处理请求时发生异常", e);
            }
        });
    }
    
    @Override
    public CompletableFuture<Void> onResponse(FullHttpResponse response, FullHttpRequest request) {
        return CompletableFuture.runAsync(() -> {
            try {
                // 1. 从 request 中获取 requestId
                String requestId = request.headers().get("X-Request-ID");
                if (requestId == null) {
                    // 如果没有 requestId，尝试从 URL 或其他信息生成
                    requestId = generateRequestId(request);
                }
                
                // 2. 获取请求时间戳
                Long requestTimestamp = requestTimestamps.get(requestId);
                long latency = 0;
                if (requestTimestamp != null) {
                    latency = System.currentTimeMillis() - requestTimestamp;
                    requestTimestamps.remove(requestId); // 清理
                }
                
                // 3. 同时访问 request 和 response，进行配对分析
                logger.info("✅ 收到响应 [{}]: {} {} -> {} (延迟：{} ms)", 
                    requestId,
                    request.method(), 
                    request.uri(),
                    response.status().code(),
                    latency);
                
                // 4. 可以在此处进行更多配对分析：
                // - 比较请求和响应的 Content-Type
                // - 检查响应体是否匹配请求预期
                // - 统计特定接口的成功率
                // - 等等...
                
            } catch (Exception e) {
                logger.error("处理响应时发生异常", e);
            }
        });
    }
    
    /**
     * 生成请求的唯一标识
     * 可以根据实际需求调整生成策略
     */
   private String generateRequestId(FullHttpRequest request) {
        // 方案 1: 使用时间戳 + 随机数
        return System.currentTimeMillis() + "-" + System.nanoTime();
        
        // 方案 2: 使用 URL + Method + 时间戳
        // return request.method().name() + ":" + request.uri() + ":" + System.currentTimeMillis();
        
        // 方案 3: 如果请求头中已有 X-Request-ID，直接使用
        // String existingId = request.headers().get("X-Request-ID");
        // if (existingId != null) return existingId;
    }
    
    /**
     * 单参数版本（向后兼容）
     * 如果不实现双参数版本，会调用这个默认实现
     */
    @Override
    public CompletableFuture<Void> onResponse(FullHttpResponse response) {
        // 这个版本无法访问 request，只能处理响应本身
        logger.debug("处理响应（无 request 上下文）: {}", response.status());
        return CompletableFuture.completedFuture(null);
    }
}
