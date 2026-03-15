package com.pastekit.proxy.handler;

import com.pastekit.proxy.cert.DynamicCertManager;
import com.pastekit.proxy.interceptor.InterceptorChain;
import io.netty.channel.ChannelInitializer;
import io.netty.channel.ChannelPipeline;
import io.netty.channel.EventLoopGroup;
import io.netty.channel.socket.SocketChannel;
import io.netty.handler.codec.http.HttpClientCodec;
import io.netty.handler.codec.http.HttpContentDecompressor;
import io.netty.handler.codec.http.HttpObjectAggregator;
import io.netty.handler.codec.http.HttpServerCodec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 代理服务器初始化器
 * 根据请求类型（HTTP vs HTTPS）动态添加 Handler
 */
public class ProxyInitializer extends ChannelInitializer<SocketChannel> {
    
    private static final Logger logger = LoggerFactory.getLogger(ProxyInitializer.class);
    
    private final DynamicCertManager certManager;
    private final InterceptorChain interceptorChain;
    private final EventLoopGroup clientGroup;

    /**
     * 最大 HTTP 内容长度（10MB）
     */
    private static final int MAX_CONTENT_LENGTH = 10 * 1024 * 1024;
    
    public ProxyInitializer(DynamicCertManager certManager, InterceptorChain interceptorChain, EventLoopGroup clientGroup) {
        this.certManager = certManager;
        this.interceptorChain = interceptorChain;
        this.clientGroup = clientGroup;
    }
    
    @Override
    protected void initChannel(SocketChannel ch) throws Exception {
        ChannelPipeline pipeline = ch.pipeline();
        
        // 1. HTTP 编解码器
        pipeline.addLast(new HttpServerCodec());
        
        // 2. HTTP 内容解压缩器
        pipeline.addLast(new HttpContentDecompressor());
        
        // 3. HTTP 内容聚合器（将多个 Chunk 聚合成一个完整请求）
        pipeline.addLast(new HttpObjectAggregator(MAX_CONTENT_LENGTH));
        
        // 4. 路由处理器（根据请求类型自动添加合适的处理器，然后移除自己）
        pipeline.addLast(new ProxyRouterHandler(certManager, interceptorChain, clientGroup));

        logger.debug("代理通道初始化完成");
    }
}
