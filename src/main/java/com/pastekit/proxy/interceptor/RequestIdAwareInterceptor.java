package com.pastekit.proxy.interceptor;

import com.pastekit.proxy.dto.MockDecision;
import io.netty.handler.codec.http.FullHttpRequest;
import io.netty.handler.codec.http.FullHttpResponse;

import java.util.Optional;
import java.util.concurrent.CompletableFuture;

/**
 * 支持 RequestId 的拦截器接口
 * 继承自 ProxyInterceptor，增加访问 requestId 的能力
 */
public interface RequestIdAwareInterceptor extends ProxyInterceptor {
    
    /**
     * 拦截 HTTP 请求（可访问 requestId）
     * @param request HTTP 请求对象
     * @param requestId 请求的唯一标识
     * @return CompletableFuture，允许异步处理
     */
    default CompletableFuture<Void> onRequest(FullHttpRequest request, String requestId) {
        // 默认调用单参数版本
       return onRequest(request);
    }
    
    /**
     * 拦截 HTTP 响应（可访问 requestId）
     * @param response HTTP 响应对象
     * @param requestId 请求的唯一标识
     * @return CompletableFuture，允许异步处理
     */
   default CompletableFuture<Void> onResponse(FullHttpResponse response, String requestId) {
        // 默认调用单参数版本
       return onResponse(response);
    }
    
    /**
     * 拦截 HTTP 响应（同时访问 request 和 requestId）
     * @param response HTTP 响应对象
     * @param request 关联的 HTTP 请求对象
     * @param requestId 请求的唯一标识
     * @return CompletableFuture，允许异步处理
     */
  default CompletableFuture<Void> onResponse(FullHttpResponse response, FullHttpRequest request, String requestId) {
        // 默认调用双参数版本（带 requestId）
    return onResponse(response, requestId);
    }
    
    /**
     * 同步发送消息并等待对端返回 mock 判断结果
     * @param request HTTP 请求对象
     * @param requestId 请求的唯一标识
     * @return Optional<Boolean> true 表示需要 mock，false 表示不需要，空表示超时或无响应
     */
    default MockDecision shouldMock(FullHttpRequest request, String requestId) {
        // 默认返回 false，不进行 mock
        return null;
    }
}
