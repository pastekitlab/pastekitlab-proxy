package com.pastekit.proxy.handler;

import com.pastekit.proxy.interceptor.InterceptorChain;
import io.netty.channel.Channel;
import io.netty.channel.ChannelFutureListener;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.SimpleChannelInboundHandler;
import io.netty.handler.codec.http.FullHttpRequest;
import io.netty.handler.codec.http.FullHttpResponse;
import io.netty.handler.codec.http.HttpHeaderNames;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.CompletableFuture;

/**
 * HTTPS 响应处理器
 * 处理来自远程服务器的响应
 */
public class HttpsResponseHandler extends SimpleChannelInboundHandler<FullHttpResponse> {
   private static final Logger logger= LoggerFactory.getLogger(HttpsMitmHandler.class);

   private final Channel clientChannel;
   private final InterceptorChain interceptorChain;

   public HttpsResponseHandler(Channel clientChannel, InterceptorChain interceptorChain) {
        super(false);  // 禁用自动释放
        this.clientChannel = clientChannel;
        this.interceptorChain = interceptorChain;
    }

    @Override
  protected void channelRead0(ChannelHandlerContext ctx, FullHttpResponse response) throws Exception {
        logger.debug("收到远程服务器响应：{} {} ({} bytes)", 
               response.status().code(), response.status().reasonPhrase(),
               response.content().readableBytes());
        
        // 关键：从 Channel 属性中获取对应的 request
        FullHttpRequest request = clientChannel.attr(HttpsMitmHandler.CURRENT_REQUEST).get();
        String requestId =clientChannel.attr(HttpsMitmHandler.REQUEST_ID).get();

        if (request != null) {
            logger.debug("找到关联的 request: {} {}", request.method(), request.uri());
        } else {
            logger.debug("未找到关联的 request");
        }

        // 确保 Content-Length 正确
       response.headers().remove(HttpHeaderNames.TRANSFER_ENCODING);
       response.headers().set(HttpHeaderNames.CONTENT_LENGTH,
               response.content().readableBytes());

        // 检查客户端通道是否仍然活跃
        if (!clientChannel.isActive()) {
            logger.warn("客户端通道已关闭，丢弃响应");
           return;
        }
        
        // 调用拦截器链处理响应（异步）
      CompletableFuture<Void> processFuture = interceptorChain.processResponse(response, request,requestId);
        
      processFuture.thenRun(() -> {
           // 发送响应到客户端
         clientChannel.writeAndFlush(response.retainedDuplicate())
                  .addListener((ChannelFutureListener) future -> {
                      if (!future.isSuccess()) {
                          logger.error("发送响应到客户端失败：{}", future.cause().getMessage());
                         ctx.close();
                      } else {
                          logger.debug("成功发送响应到客户端");
                      }
                  });
       }).exceptionally(ex -> {
           logger.error("拦截器处理响应异常", ex);
           // 即使拦截器失败也继续发送响应
         clientChannel.writeAndFlush(response.retainedDuplicate());
         return null;
       });
    }

    @Override
    public void channelInactive(ChannelHandlerContext ctx) throws Exception {
        if (clientChannel.isActive()) {
            clientChannel.close();
        }
        super.channelInactive(ctx);
    }

    @Override
    public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) throws Exception {
        logger.error("HTTPS 响应处理器异常", cause);
        ctx.close();
    }
}
