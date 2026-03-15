package com.pastekit.proxy.example;

import com.pastekit.proxy.interceptor.ProxyInterceptor;
import io.netty.handler.codec.http.FullHttpRequest;
import io.netty.handler.codec.http.FullHttpResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.CompletableFuture;

/**
 * AI 分析拦截器示例
 * 演示如何实现自定义拦截器来采集和分析流量数据
 */
public class AiAnalysisInterceptor implements ProxyInterceptor {
    
    private static final Logger logger = LoggerFactory.getLogger(AiAnalysisInterceptor.class);
    
    /**
     * 请求计数器
     */
    private long requestCount = 0;
    
    /**
     * 响应计数器
     */
    private long responseCount = 0;
    
    @Override
    public CompletableFuture<Void> onRequest(FullHttpRequest request) {
        return CompletableFuture.runAsync(() -> {
            synchronized (this) {
                requestCount++;
            }
            
            String url = extractUrl(request);
            String method = request.method().name();
            
            // 打印请求信息（模拟数据采集）
            logger.info("[AI 分析] 请求 #{}: {} {}", requestCount, method, url);
            
            // 可以在这里添加更复杂的分析逻辑
            // 例如：
            // - 提取特定 Header
            // - 分析请求体内容
            // - 调用 AI 服务进行实时分析
            // - 记录到数据库或消息队列
            
            if (logger.isDebugEnabled()) {
                logger.debug("请求 Headers:");
                request.headers().forEach(header -> 
                    logger.debug("  {}: {}", header.getKey(), header.getValue()));
            }
        });
    }
    
    @Override
    public CompletableFuture<Void> onResponse(FullHttpResponse response) {
        return CompletableFuture.runAsync(() -> {
            synchronized (this) {
                responseCount++;
            }
            
            int statusCode = response.status().code();
            
            // 打印响应信息
            logger.info("[AI 分析] 响应 #{}: HTTP {}", responseCount, statusCode);
            
            // 可以根据状态码进行分类统计
            if (statusCode >= 200 && statusCode < 300) {
                logger.debug("成功响应");
            } else if (statusCode >= 400 && statusCode < 500) {
                logger.warn("客户端错误：{}", statusCode);
            } else if (statusCode >= 500) {
                logger.error("服务器错误：{}", statusCode);
            }
            
            // 可以在这里添加响应分析逻辑
            // 例如：
            // - 检查响应是否包含敏感信息
            // - 分析响应时间
            // - 检测异常模式
            
        });
    }
    
    @Override
    public void onConnect(String host, int port) {
        logger.info("[AI 分析] HTTPS 隧道建立：{}:{}", host, port);
    }
    
    @Override
    public void onError(Throwable cause, boolean isRequest) {
        logger.error("[AI 分析] 发生错误：{}", isRequest ? "请求阶段" : "响应阶段", cause);
    }
    
    /**
     * 获取请求总数
     */
    public synchronized long getRequestCount() {
        return requestCount;
    }
    
    /**
     * 获取响应总数
     */
    public synchronized long getResponseCount() {
        return responseCount;
    }
    
    /**
     * 从请求中提取 URL
     */
    private String extractUrl(FullHttpRequest request) {
        String host = request.headers().get("Host");
        String uri = request.uri();
        
        if (uri.startsWith("http://") || uri.startsWith("https://")) {
            return uri;
        }
        
        if (host != null) {
            return "http://" + host + uri;
        }
        
        return uri;
    }
}
