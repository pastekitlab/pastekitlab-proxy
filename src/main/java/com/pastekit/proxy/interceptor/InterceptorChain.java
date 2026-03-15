package com.pastekit.proxy.interceptor;

import io.netty.handler.codec.http.FullHttpRequest;
import io.netty.handler.codec.http.FullHttpResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 拦截器链（责任链模式）
 * 按顺序执行所有注册的拦截器，支持线程安全的动态添加/删除
 */
public class InterceptorChain {
    
    private static final Logger logger = LoggerFactory.getLogger(InterceptorChain.class);
    
    /**
     * 使用 CopyOnWriteArrayList 保证遍历时的线程安全
     */
    private final List<ProxyInterceptor> interceptors = new CopyOnWriteArrayList<>();
    
    /**
     * 添加拦截器到链尾
     */
    public void addInterceptor(ProxyInterceptor interceptor) {
        interceptors.add(interceptor);
        logger.info("添加拦截器：{}", interceptor.getClass().getSimpleName());
    }
    
    /**
     * 移除拦截器
     */
    public void removeInterceptor(ProxyInterceptor interceptor) {
        if (interceptors.remove(interceptor)) {
            logger.info("移除拦截器：{}", interceptor.getClass().getSimpleName());
        }
    }
    
    /**
     * 处理请求（按顺序调用所有拦截器）
     */
    public CompletableFuture<Void> processRequest(FullHttpRequest request) {
       return processRequest(request, null);
    }
    
    /**
     * 处理请求（支持传递 requestId）
     * @param request HTTP 请求
     * @param requestId 请求的唯一标识（可选，如果为 null 则从 request 头中获取）
     */
    public CompletableFuture<Void> processRequest(FullHttpRequest request, String requestId) {
        if (interceptors.isEmpty()) {
           return CompletableFuture.completedFuture(null);
        }
        
      CompletableFuture<Void> chain = CompletableFuture.completedFuture(null);
        
        // 如果 requestId 为 null，尝试从 request 头中获取
        String finalRequestId = requestId != null ? requestId : request.headers().get("X-Request-ID");
        
        for (ProxyInterceptor interceptor : interceptors) {
            chain = chain.thenCompose(v -> {
                try {
                    // 如果拦截器支持 requestId，则传递
                    if (finalRequestId != null && interceptor instanceof RequestIdAwareInterceptor) {
                      return ((RequestIdAwareInterceptor) interceptor).onRequest(request, finalRequestId);
                    } else {
                      return interceptor.onRequest(request);
                    }
                } catch (Exception e) {
                    logger.error("拦截器处理请求失败：{}", interceptor.getClass().getName(), e);
                    // 单个拦截器失败不影响后续执行
                  return CompletableFuture.completedFuture(null);
                }
            });
        }
        
       return chain;
    }
    
    /**
     * 处理响应（按顺序调用所有拦截器）
     */
    public CompletableFuture<Void> processResponse(FullHttpResponse response) {
        return processResponse(response, null);
    }
    
    /**
     * 处理响应（按顺序调用所有拦截器，支持关联 request）
     * @param response HTTP 响应
     * @param request 关联的 HTTP 请求（可选，用于 request-response 配对）
     */
  public CompletableFuture<Void> processResponse(FullHttpResponse response, FullHttpRequest request) {
        // 从 request 或 Channel 属性中获取 requestId
        String requestId = null;
        if (request != null) {
          requestId = request.headers().get("X-Request-ID");
        }
      return processResponse(response, request, requestId);
    }
    
    /**
     * 处理响应（按顺序调用所有拦截器，支持关联 request 和 requestId）
     * @param response HTTP 响应
     * @param request 关联的 HTTP 请求（可选）
     * @param requestId 请求的唯一标识（可选）
     */
  public CompletableFuture<Void> processResponse(FullHttpResponse response, FullHttpRequest request, String requestId) {
        if (interceptors.isEmpty()) {
           return CompletableFuture.completedFuture(null);
        }
        
      CompletableFuture<Void> chain = CompletableFuture.completedFuture(null);
        
        for (ProxyInterceptor interceptor : interceptors) {
            chain = chain.thenCompose(v -> {
                try {
                    // 优先使用 PairInterceptor + RequestIdAwareInterceptor 的组合
                    if (request != null && interceptor instanceof PairInterceptor) {
                        PairInterceptor pairInterceptor = (PairInterceptor) interceptor;
                        if (request != null && interceptor instanceof RequestIdAwareInterceptor) {
                          return ((RequestIdAwareInterceptor) interceptor).onResponse(response, request, requestId);
                        } else {
                          return pairInterceptor.onResponse(response, request);
                        }
                    } else if (request != null && interceptor instanceof RequestIdAwareInterceptor) {
                       // 只支持 requestId
                     return ((RequestIdAwareInterceptor) interceptor).onResponse(response, requestId);
                    } else {
                      return interceptor.onResponse(response);
                    }
                } catch (Exception e) {
                    logger.error("拦截器处理响应失败：{}", interceptor.getClass().getName(), e);
                  return CompletableFuture.completedFuture(null);
                }
            });
        }
        
     return chain;
    }
    
    /**
     * 通知所有拦截器 CONNECT 事件
     */
    public void onConnect(String host, int port) {
        for (ProxyInterceptor interceptor : interceptors) {
            try {
                interceptor.onConnect(host, port);
            } catch (Exception e) {
                logger.error("拦截器处理 CONNECT 失败：{}", interceptor.getClass().getName(), e);
            }
        }
    }
    
    /**
     * 通知所有拦截器错误事件
     */
    public void onError(Throwable cause, boolean isRequest) {
        for (ProxyInterceptor interceptor : interceptors) {
            try {
                interceptor.onError(cause, isRequest);
            } catch (Exception e) {
                logger.error("拦截器处理错误失败：{}", interceptor.getClass().getName(), e);
            }
        }
    }
    
    /**
     * 获取拦截器数量
     */
    public int size() {
        return interceptors.size();
    }
}
