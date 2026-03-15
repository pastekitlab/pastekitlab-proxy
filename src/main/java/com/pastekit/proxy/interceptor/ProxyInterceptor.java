package com.pastekit.proxy.interceptor;

import io.netty.handler.codec.http.FullHttpRequest;
import io.netty.handler.codec.http.FullHttpResponse;

import java.util.concurrent.CompletableFuture;

/**
 * 代理拦截器接口
 * 用于在请求和响应处理流程中插入自定义逻辑
 */
public interface ProxyInterceptor {
    
    /**
     * 拦截 HTTP 请求
     * @param request HTTP 请求对象
     * @return CompletableFuture，允许异步处理
     */
    CompletableFuture<Void> onRequest(FullHttpRequest request);
    
    /**
     * 拦截 HTTP 响应
     * @param response HTTP 响应对象
     * @return CompletableFuture，允许异步处理
     */
    CompletableFuture<Void> onResponse(FullHttpResponse response);
    
    /**
     * CONNECT 方法回调（用于 HTTPS 隧道建立）
     * @param host 目标主机
     * @param port 目标端口
     */
    default void onConnect(String host, int port) {
        // 默认空实现
    }
    
    /**
     * 错误处理回调
     * @param cause 异常原因
     * @param isRequest true 表示请求阶段，false 表示响应阶段
     */
    default void onError(Throwable cause, boolean isRequest) {
        // 默认空实现
    }
}
