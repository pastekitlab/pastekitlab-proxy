package com.pastekit.proxy.interceptor;

import io.netty.handler.codec.http.FullHttpRequest;
import io.netty.handler.codec.http.FullHttpResponse;

import java.util.concurrent.CompletableFuture;

/**
 * 支持 Request-Response 配对的拦截器接口
 * 继承自 RequestIdAwareInterceptor，增加同时访问 request 和 response 的能力，并自动支持 requestId
 */
public interface PairInterceptor extends RequestIdAwareInterceptor {
    
    /**
     * 拦截 HTTP 响应（可访问对应的请求）
     * @param response HTTP 响应对象
     * @param request 关联的 HTTP 请求对象
     * @return CompletableFuture，允许异步处理
     */
    default CompletableFuture<Void> onResponse(FullHttpResponse response, FullHttpRequest request) {
        // 默认调用单参数版本
      return onResponse(response);
    }
    
    /**
     * 拦截 HTTP 响应（可访问对应的请求和 requestId）
     * @param response HTTP 响应对象
     * @param request 关联的 HTTP 请求对象
     * @param requestId 请求的唯一标识
     * @return CompletableFuture，允许异步处理
     */
  default CompletableFuture<Void> onResponse(FullHttpResponse response, FullHttpRequest request, String requestId) {
        // 默认调用双参数版本
     return onResponse(response, request);
    }
}
