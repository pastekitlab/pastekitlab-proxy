package com.pastekit.proxy.handler;

import com.pastekit.proxy.cert.DynamicCertManager;
import com.pastekit.proxy.interceptor.InterceptorChain;
import io.netty.bootstrap.Bootstrap;
import io.netty.buffer.Unpooled;
import io.netty.channel.*;
import io.netty.handler.codec.http.*;
import io.netty.handler.ssl.SslContext;
import io.netty.handler.ssl.SslContextBuilder;
import io.netty.handler.ssl.SslHandler;
import io.netty.handler.ssl.util.InsecureTrustManagerFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.net.ssl.SSLEngine;
import java.nio.charset.StandardCharsets;
import java.security.cert.X509Certificate;

/**
 * HTTPS MITM 处理器
 * 处理 HTTPS CONNECT 请求，建立中间人SSL隧道
 */
public class HttpsMitmHandler extends SimpleChannelInboundHandler<FullHttpRequest> {

    private static final Logger logger = LoggerFactory.getLogger(HttpsMitmHandler.class);

    /**
     * Channel 属性：标记该连接是否已建立 HTTPS 隧道
     */
    public static final io.netty.util.AttributeKey<Boolean> HTTPS_TUNNEL_ESTABLISHED =
        io.netty.util.AttributeKey.valueOf("HTTPS_TUNNEL_ESTABLISHED");
    
    /**
     * Channel 属性：存储当前的 HTTP 请求，用于 response 阶段关联
     */
    public static final io.netty.util.AttributeKey<FullHttpRequest> CURRENT_REQUEST =
        io.netty.util.AttributeKey.valueOf("CURRENT_REQUEST");
    
    /**
     * Channel 属性：存储请求的唯一标识，用于全链路追踪
     */
    public static final io.netty.util.AttributeKey<String> REQUEST_ID =
        io.netty.util.AttributeKey.valueOf("REQUEST_ID");

    private final DynamicCertManager certManager;
    private final InterceptorChain interceptorChain;
    private final EventLoopGroup clientGroup;

    public HttpsMitmHandler(DynamicCertManager certManager, InterceptorChain interceptorChain, EventLoopGroup clientGroup) {
        super(false);
        this.certManager = certManager;
        this.interceptorChain = interceptorChain;
        this.clientGroup = clientGroup;
    }

    @Override
    protected void channelRead0(ChannelHandlerContext ctx, FullHttpRequest request) {
        // 检查是否已建立 HTTPS 隧道
        Boolean tunnelEstablished = ctx.channel().attr(HTTPS_TUNNEL_ESTABLISHED).get();
        if (tunnelEstablished != null && tunnelEstablished) {
            logger.debug("HTTPS 隧道已建立，跳过此处理器");
            ctx.fireChannelRead(request.retain());
            return;
        }

        if (request.method() == HttpMethod.CONNECT) {
            handleConnect(ctx, request);
        } else {
            // 对于已通过 SSL 隧道的请求，先读取完整请求，判断 mock 还是转发
            handleHttpsRequest(ctx, request);
        }
    }

    /**
     * 处理 HTTPS 请求（SSL 隧道建立后）
     * 优化逻辑：先读取完整请求，判断 mock 还是转发
     */
    private void handleHttpsRequest(ChannelHandlerContext ctx, FullHttpRequest request) {
        logger.info("=== 开始处理 HTTPS 请求：{} {}", request.method(), request.uri());
        
        // 1. 调用拦截器链处理请求（异步）
        interceptorChain.processRequest(request)
            .thenAccept(v -> {
                // 2. 拦截器处理完成后，检查请求是否已被修改或标记为 mock
                // 注意：FullHttpRequest 可能已被拦截器修改
                // 如果需要 mock，拦截器应该设置特殊标记或直接生成响应
                
                // 3. 判断是否需要连接远程服务器
                // 简单判断：如果请求的 Host 在 SSL Pinning 列表中，直接转发
                String host = request.headers().get(HttpHeaderNames.HOST);
                if (host != null && isSSLPinningDomain(host)) {
                    logger.warn("⚠️ SSL Pinning 域名，需要直接转发（但已在隧道中，需特殊处理）: {}", host);
                    // 这种情况理论上不会发生，因为 SSL Pinning 域名在 CONNECT 阶段就会被识别
                    // 如果发生，说明是动态判断，需要特殊处理
                    ctx.fireChannelRead(request.retain());
                } else {
                    // 正常 MITM 处理：连接到远程服务器并转发
                    logger.info("=== 准备转发请求到远程服务器");
                    ctx.fireChannelRead(request.retain());
                }
            })
            .exceptionally(ex -> {
                logger.error("=== 拦截器链处理失败", ex);
                // 拦截器失败不影响转发
                ctx.fireChannelRead(request.retain());
                return null;
            });
    }
    
    /**
     * 处理 CONNECT 请求，建立 SSL 隧道
     */
    private void handleConnect(ChannelHandlerContext ctx, FullHttpRequest request) {
        String uri = request.uri();
        String[] parts = uri.split(":");

        if (parts.length != 2) {
            logger.error("CONNECT URI 格式错误：{}", uri);
            sendErrorResponse(ctx, HttpResponseStatus.BAD_REQUEST);
            return;
        }

        String host = parts[0];
        int port;
        try {
            port = Integer.parseInt(parts[1]);
        } catch (NumberFormatException e) {
            logger.error("CONNECT 端口格式错误：{}", parts[1]);
            sendErrorResponse(ctx, HttpResponseStatus.BAD_REQUEST);
            return;
        }

        logger.info("收到 HTTPS CONNECT 请求：{}:{}", host, port);
        interceptorChain.onConnect(host, port);
        
        // 🔍 检查是否是使用 SSL Pinning 的域名
        if (isSSLPinningDomain(host)) {
            logger.warn("⚠️ 检测到 SSL Pinning 域名，将直接转发不解密：{}", host);
            connectToRemoteAndForward(ctx, host, port);  // 直接转发
        } else {
            connectToRemote(ctx, host, port);  // 正常 MITM
        }
    }
    
    /**
     * 判断是否是使用 SSL Pinning 的域名 (不进行 MITM)
     */
    private boolean isSSLPinningDomain(String host) {
        // 常见使用 SSL Pinning 的域名列表
        return host.contains(".amemv.com") ||      // 抖音/头条系
               host.contains(".dbankcloud.com") ||  // 华为云
               host.contains(".dbankcloud.cn") ||   // 华为云 (国内)
               host.contains(".hicloud.com") ||     // 华为
                host.contains(".huawei.com") ||     // 华为

                host.contains(".bytetos.com") ||     // 字节系
               host.contains(".snssdk.com") ||      // 字节 SDK
               host.contains(".zijieapi.com") ||    // 字节 API
               host.contains(".bytedance.com") ||   // 字节
               host.contains(".tiktokv.com") ||     // TikTok
               host.contains(".google.com") ||      // Google
               host.contains(".apple.com") ||       // Apple
               host.contains("facebook.com") ||     // Facebook
               host.contains(".twitter.com") ;   // Twitter
    }

    /**
     * 连接到远程 HTTPS 服务器
     */
    private void connectToRemote(ChannelHandlerContext ctx, String host, int port) {
        Bootstrap bootstrap = new Bootstrap();
        bootstrap.group(clientGroup)
                .channel(ctx.channel().getClass())
                .handler(new ChannelInitializer<Channel>() {
                    @Override
                    protected void initChannel(Channel ch) throws Exception {
                        // 为远程连接添加客户端SSL Handler
                        // 关键：完全禁用SSL验证和主机名验证
                        try {
                            SslContext clientSslContext = SslContextBuilder.forClient()
                                    .trustManager(InsecureTrustManagerFactory.INSTANCE)
                                    .build();

                            SSLEngine engine = clientSslContext.newEngine(ch.alloc(), host, port);

                            // 设置支持的协议版本
                            engine.setEnabledProtocols(new String[]{"TLSv1", "TLSv1.2", "TLSv1.3"});

                            // 禁用主机名验证 - 关键
                            try {
                                javax.net.ssl.SSLParameters sslParams = engine.getSSLParameters();
                                if (sslParams != null) {
                                    // 禁用端点识别算法（主机名验证）
                                    sslParams.setEndpointIdentificationAlgorithm(null);
                                    engine.setSSLParameters(sslParams);
                                    logger.debug("已禁用主机名验证：{}:{}", host, port);
                                } else {
                                    logger.debug("SSLParameters为null，跳过主机名验证设置：{}:{}", host, port);
                                }
                            } catch (UnsupportedOperationException e) {
                                logger.debug("此JVM不支持禁用主机名验证（预期行为），继续：{}:{}", host, port);
                            } catch (Exception e) {
                                logger.debug("设置SSL参数异常，继续使用默认配置：{}:{}, 异常: {}",
                                        host, port, e.getMessage());
                            }

                            SslHandler remoteSslHandler = new SslHandler(engine);
                            ch.pipeline().addLast("remoteSsl", remoteSslHandler);
                            logger.debug("远程SSL Handler已添加：{}:{}", host, port);

                            // 添加SSL握手监听 - 用于诊断
                            remoteSslHandler.handshakeFuture().addListener(future -> {
                                if (future.isSuccess()) {
                                    logger.debug("✓ 与远程服务器的SSL握手成功：{}:{}", host, port);
                                } else {
                                    Throwable cause = future.cause();
                                    if (cause != null) {
                                        logger.warn("✗ 与远程服务器的SSL握手失败：{}:{}, 原因: {}",
                                                host, port, cause.getMessage(), cause);
                                    } else {
                                        logger.warn("✗ 与远程服务器的SSL握手失败：{}:{}, 原因: 未知错误", host, port);
                                    }
                                }
                            });
                        } catch (Exception e) {
                            logger.error("创建远程SSL Handler失败：{}:{}", host, port, e);
                            ch.close();
                        }
                        ch.pipeline().addLast(new RemoteChannelHandler(ctx));
                    }
                })
                .option(ChannelOption.SO_KEEPALIVE, true)
                .option(ChannelOption.TCP_NODELAY, true)
                .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, 10000);

        ChannelFuture connectFuture = bootstrap.connect(host, port);
        connectFuture.addListener((ChannelFutureListener) future -> {
            if (future.isSuccess()) {
                Channel remoteChannel = future.channel();
                logger.info("✓ 已连接到远程 HTTPS 服务器：{}:{}", host, port);
                setupSSLTunnel(ctx, remoteChannel, host, host, port);
            } else {
                Throwable cause = future.cause();
                if (cause != null) {
                    logger.error("✗ 连接远程 HTTPS 服务器失败：{}:{}, 异常信息: {}",
                            host, port, cause.getMessage(), cause);
                } else {
                    logger.error("✗ 连接远程 HTTPS 服务器失败：{}:{}, 原因未知", host, port);
                }
                sendErrorResponse(ctx, HttpResponseStatus.BAD_GATEWAY);
            }
        });
    }

    /**
     * 连接到远程 HTTPS 服务器并直接转发 (不 MITM)
     */
    private void connectToRemoteAndForward(ChannelHandlerContext ctx, String host, int port) {
        Bootstrap bootstrap = new Bootstrap();
        bootstrap.group(clientGroup)
                .channel(ctx.channel().getClass())
                .handler(new ChannelInitializer<Channel>() {
                    @Override
                    protected void initChannel(Channel ch) throws Exception {
                        // 不添加 SSL Handler，直接转发加密流量
                        ch.pipeline().addLast(new RemoteChannelHandler(ctx));
                        logger.debug("已添加直接转发器：{}:{}", host, port);
                    }
                })
                .option(ChannelOption.SO_KEEPALIVE, true)
                .option(ChannelOption.TCP_NODELAY, true)
                .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, 10000);

        ChannelFuture connectFuture = bootstrap.connect(host, port);
        connectFuture.addListener((ChannelFutureListener) future -> {
            if (future.isSuccess()) {
                Channel remoteChannel = future.channel();
                logger.info("✅ 已建立直接转发通道：{}:{}", host, port);
                
                // 发送 200 OK
                FullHttpResponse response = new DefaultFullHttpResponse(
                    HttpVersion.HTTP_1_1,
                    HttpResponseStatus.OK,
                    Unpooled.EMPTY_BUFFER
                );
                ctx.writeAndFlush(response).addListener((ChannelFutureListener) responseFuture -> {
                    if (responseFuture.isSuccess()) {
                        logger.info("✅ 200 OK 已发送 (SSL Pinning 域名)");
                        setupBytesRelay(ctx, remoteChannel, host);  // 传递主机名用于日志
                    } else {
                        logger.error("❌ 发送 200 OK 失败：{}", responseFuture.cause().getMessage());
                        ctx.close();
                        remoteChannel.close();
                    }
                });
            } else {
                logger.error("❌ 连接远程服务器失败：{}:{}", host, port);
                sendErrorResponse(ctx, HttpResponseStatus.BAD_GATEWAY);
            }
        });
    }

    /**
     * 建立SSL隧道
     * 1. 先发送200 OK（此时HttpServerCodec还在pipeline中）
     * 2. 然后移除HTTP处理器
     * 3. 为客户端添加SSL Handler（MITM）
     * 4. 建立双向字节转发
     */
    private void setupSSLTunnel(ChannelHandlerContext clientCtx, Channel remoteChannel, 
                                String hostname, String remoteHost, int remotePort) {
        try {
            long timestamp = System.currentTimeMillis(); // 记录开始时间
            ChannelPipeline clientPipeline = clientCtx.pipeline();

            SslContext sslContext = certManager.getServerSslContext(hostname);
            SSLEngine sslEngine = sslContext.newEngine(clientCtx.alloc());
            sslEngine.setUseClientMode(false);
            
            // 明确指定 TLS 协议版本（浏览器要求）
            sslEngine.setEnabledProtocols(new String[]{"TLSv1", "TLSv1.2", "TLSv1.3"});

            // 配置安全的加密套件（按优先级排序）
            String[] enabledCiphers = new String[] {
                // TLS 1.3 加密套件
                "TLS_AES_256_GCM_SHA384",
                "TLS_CHACHA20_POLY1305_SHA256",
                "TLS_AES_128_GCM_SHA256",
                // TLS 1.2 ECDHE 加密套件（前向安全）
                "TLS_ECDHE_RSA_WITH_AES_256_GCM_SHA384",
                "TLS_ECDHE_RSA_WITH_AES_128_GCM_SHA256",
                "TLS_ECDHE_RSA_WITH_CHACHA20_POLY1305_SHA256",
                // TLS 1.2 DHE 加密套件
                "TLS_DHE_RSA_WITH_AES_256_GCM_SHA384",
                "TLS_DHE_RSA_WITH_AES_128_GCM_SHA256"
            };
            
            // 过滤出引擎支持的加密套件
            java.util.Set<String> supportedCiphers = new java.util.HashSet<>();
            for (String cipher : sslEngine.getSupportedCipherSuites()) {
                supportedCiphers.add(cipher);
            }
            
            java.util.List<String> finalCiphers = new java.util.ArrayList<>();
            for (String cipher : enabledCiphers) {
                if (supportedCiphers.contains(cipher)) {
                    finalCiphers.add(cipher);
                }
            }
            
            // 如果没有任何匹配的加密套件，使用默认值
            if (finalCiphers.isEmpty()) {
                sslEngine.setEnabledCipherSuites(sslEngine.getEnabledCipherSuites());
                logger.debug("使用默认加密套件：{}", hostname);
            } else {
                sslEngine.setEnabledCipherSuites(finalCiphers.toArray(new String[0]));
                logger.debug("配置加密套件 [{}]：{}", finalCiphers.size(), hostname);
            }

            logger.info("🔐 SSL 引擎配置完成 [TLS 1.2/1.3]：{}", hostname);
            SslHandler clientSslHandler = new SslHandler(sslEngine);

            // 标记隧道已建立
            clientCtx.channel().attr(HTTPS_TUNNEL_ESTABLISHED).set(true);

            // 🔍 在握手前记录证书链信息 (从 DynamicCertManager 获取)
            try {
                // 通过 certManager 获取 CA证书信息
                X509Certificate caCert = certManager.getCaCert();
                logger.info("📋 即将使用的证书链:");
                logger.info("  [0] 服务器证书：将动态生成 (包含 SAN)");
                logger.info("  [1] CA证书主题：{}", caCert.getSubjectDN().getName());
                logger.info("  [1] CA证书颁发者：{}", caCert.getIssuerDN().getName());
                
                boolean isSelfSigned = caCert.getSubjectDN().equals(caCert.getIssuerDN());
                logger.info("  [1] CA 类型：{}", isSelfSigned ? "自签名根证书" : "中间证书");
                
                // 注意：Netty 的 SslContext 不直接暴露证书链，需要通过 SSLSession 获取
                // 这里我们提前从 certManager 获取信息
            } catch (Exception e) {
                logger.error("获取证书链信息失败", e);
            }

            // 先发送200 OK响应（此时HttpServerCodec还在pipeline中）
            FullHttpResponse response = new DefaultFullHttpResponse(
                HttpVersion.HTTP_1_1,
                HttpResponseStatus.OK,
                Unpooled.EMPTY_BUFFER
            );
            clientCtx.writeAndFlush(response).addListener((ChannelFutureListener) future -> {
                if (future.isSuccess()) {
                    logger.info("✅ 200 OK已发送");
                    // 发送完成后再移除HTTP处理器
                    try {
                        clientPipeline.remove(HttpServerCodec.class);
                        clientPipeline.remove(HttpContentDecompressor.class);
                        clientPipeline.remove(HttpObjectAggregator.class);
                    } catch (Exception e) {
                        logger.debug("HTTP处理器移除失败或不存在");
                    }

                    // 添加 SSL Handler
                    clientPipeline.addFirst("ssl", clientSslHandler);
                    logger.info("✅ SSL Handler 已添加到客户端");
                    
                    // 🔍 监听 SSL 握手结果
                    clientSslHandler.handshakeFuture().addListener(handshakeFuture -> {
                        if (handshakeFuture.isSuccess()) {
                            logger.info("✅ 与客户端的 SSL 握手成功：{}", hostname);
                            try {
                                javax.net.ssl.SSLSession session = sslEngine.getSession();
                                if (session != null) {
                                    logger.info("  协议版本：{}", session.getProtocol());
                                    logger.info("  加密套件：{}", session.getCipherSuite());
                                    logger.info("  握手时间：{} ms", 
                                        System.currentTimeMillis() - timestamp);
                                                            
                                    // 🔍 关键：记录实际发送的证书链信息
                                    java.security.cert.Certificate[] peerCerts = null;
                                    try {
                                        peerCerts = session.getPeerCertificates();
                                    } catch (javax.net.ssl.SSLPeerUnverifiedException e) {
                                        logger.warn("⚠️ 无法获取对端证书 (可能未发送): {}", e.getMessage());
                                    }
                                                            
                                    if (peerCerts != null && peerCerts.length > 0) {
                                        logger.info("  ✅ 已发送证书链长度：{}", peerCerts.length);
                                        for (int i = 0; i < peerCerts.length; i++) {
                                            if (peerCerts[i] instanceof X509Certificate) {
                                                X509Certificate cert = (X509Certificate) peerCerts[i];
                                                logger.info("    [{}] 主题：{}", i, cert.getSubjectDN().getName());
                                                logger.info("    [{}] 颁发者：{}", i, cert.getIssuerDN().getName());
                                            }
                                        }
                                    } else {
                                        logger.error("❌ 未发送任何证书给客户端!");
                                        logger.error("   这是 certificate_unknown 的根本原因!");
                                    }
                                }
                            } catch (Exception e) {
                                logger.debug("获取 SSL 会话信息失败：{}", e.getMessage());
                            }
                                                            
                            // ✅ SSL 握手成功后，添加 HTTP 处理器来读取完整请求并判断
                            logger.info("✅ SSL 握手成功，准备添加 HTTP 处理器：{}", hostname);
                            setupHttpProxying(clientCtx, remoteChannel, hostname, remoteHost, remotePort);
                        } else {
                            Throwable cause = handshakeFuture.cause();
                            logger.error("❌ 与客户端的 SSL 握手失败：{}", hostname);
                            if (cause != null) {
                                logger.error("  错误类型：{}", cause.getClass().getSimpleName());
                                logger.error("  错误信息：{}", cause.getMessage());
                                // 常见错误诊断
                                String errorMsg = cause.getMessage();
                                if (errorMsg != null) {
                                    if (errorMsg.contains("certificate")) {
                                        logger.error("  💡 提示：可能是证书链不完整或 SAN 缺失");
                                    } else if (errorMsg.contains("protocol")) {
                                        logger.error("  💡 提示：TLS 协议版本不匹配");
                                    } else if (errorMsg.contains("cipher")) {
                                        logger.error("  💡 提示：加密套件不匹配");
                                    }
                                }
                            } else {
                                logger.error("  错误原因：未知");
                            }
                        }
                    });

                    // 建立双向字节转发 (移到 SSL 握手成功后)
                } else {
                    logger.error("❌ 发送200 OK失败: {}", future.cause().getMessage());
                    clientCtx.close();
                    remoteChannel.close();
                }
            });

        } catch (Exception e) {
            logger.error("建立SSL隧道失败", e);
            clientCtx.close();
            remoteChannel.close();
        }
    }

    /**
     * 建立 HTTP 代理层（在 SSL 隧道之上）
     * 用于读取完整的 HTTP 请求并判断 mock 还是转发
     */
    private void setupHttpProxying(ChannelHandlerContext clientCtx, Channel remoteChannel, 
                                   String hostname, String remoteHost, int remotePort) {
        try {
            ChannelPipeline clientPipeline= clientCtx.pipeline();
            
            // 1. 从客户端通道移除当前处理器
            try {
               clientPipeline.remove(this);
            } catch (Exception e) {
                logger.debug("移除 HttpsMitmHandler 失败");
            }
            
            // 2. 在客户端通道添加 HTTP 编解码器和处理器
           clientPipeline.addLast("clientHttpCodec", new HttpServerCodec());
           clientPipeline.addLast("clientHttpDecompressor", new HttpContentDecompressor());
           clientPipeline.addLast("clientHttpAggregator", new HttpObjectAggregator(Integer.MAX_VALUE));
           clientPipeline.addLast(new HttpsRequestHandler(remoteChannel, interceptorChain));
            
            logger.info("✅ HTTP 代理层已建立 (客户端->服务器): {}", hostname);
            
            // 3. 在远程通道添加 HTTP 编解码器和处理器
            String remoteHandlerName = null;
            for (String name : remoteChannel.pipeline().names()) {
                ChannelHandler handler = remoteChannel.pipeline().get(name);
                if (handler instanceof RemoteChannelHandler) {
                    remoteHandlerName = name;
                    break;
                }
            }
            
            if (remoteHandlerName != null) {
                try {
                    remoteChannel.pipeline().replace(remoteHandlerName, "serverHttpCodec", 
                        new HttpClientCodec());
                    remoteChannel.pipeline().addLast("serverHttpAggregator", 
                        new HttpObjectAggregator(Integer.MAX_VALUE));
                    remoteChannel.pipeline().addLast("serverResponseHandler", 
                        new HttpsResponseHandler(clientCtx.channel(), interceptorChain));
                    logger.info("✅ HTTP 代理层已建立 (服务器->客户端): {}", hostname);
                } catch (Exception e) {
                    logger.error("替换远程通道处理器失败", e);
                }
            } else {
                // 如果找不到，直接添加到管道末尾
                remoteChannel.pipeline().addLast("serverHttpCodec", new HttpClientCodec());
                remoteChannel.pipeline().addLast("serverHttpAggregator", 
                    new HttpObjectAggregator(Integer.MAX_VALUE));
                remoteChannel.pipeline().addLast("serverResponseHandler", 
                    new HttpsResponseHandler(clientCtx.channel(), interceptorChain));
                logger.info("添加 HTTP 代理层到远程通道：{}", hostname);
            }
            
        } catch (Exception e) {
            logger.error("建立 HTTP 代理层失败", e);
           clientCtx.close();
            remoteChannel.close();
        }
    }
    
    /**
     * 建立双向字节转发
     */
    private void setupBytesRelay(ChannelHandlerContext clientCtx, Channel remoteChannel) {
        setupBytesRelay(clientCtx, remoteChannel, null);
    }
    
    /**
     * 建立双向字节转发 (带主机名用于日志)
     */
    private void setupBytesRelay(ChannelHandlerContext clientCtx, Channel remoteChannel, String hostname) {
        try {
            // 1. 从客户端通道移除当前处理器
            try {
                clientCtx.pipeline().remove(this);
            } catch (Exception e) {
                logger.debug("移除 HttpsMitmHandler 失败");
            }
    
            // 2. 添加客户端->服务器的字节转发
            clientCtx.pipeline().addLast(new BytesRelayHandler(remoteChannel, "client->server"));
            logger.info("✅ 客户端->服务器 转发器已添加");
    
            // 3. 替换远程通道的 RemoteChannelHandler 为服务器->客户端的字节转发
            // 使用 get("") 或 names() 来查找
            String remoteHandlerName = null;
            for (String name : remoteChannel.pipeline().names()) {
                ChannelHandler handler = remoteChannel.pipeline().get(name);
                if (handler instanceof RemoteChannelHandler) {
                    remoteHandlerName = name;
                    break;
                }
            }
            
            if (remoteHandlerName != null) {
                try {
                    remoteChannel.pipeline().replace(remoteHandlerName, "server->client", 
                        new BytesRelayHandler(clientCtx.channel(), "server->client"));
                    logger.info("✅ 服务器->客户端 转发器已添加");
                    return; // 成功后直接返回
                } catch (Exception e) {
                    logger.error("替换远程通道处理器失败", e);
                }
            }
            
            // 如果找不到或替换失败，直接添加到管道末尾
            logger.info("添加服务器->客户端 转发器到远程通道");
            remoteChannel.pipeline().addLast(new BytesRelayHandler(clientCtx.channel(), "server->client"));
    
            logger.info("✅ 双向字节转发已建立");
        } catch (Exception e) {
            logger.error("建立字节转发失败", e);
            clientCtx.close();
            remoteChannel.close();
        }
    }

    /**
     * 发送错误响应
     */
    private void sendErrorResponse(ChannelHandlerContext ctx, HttpResponseStatus status) {
        byte[] bytes = status.toString().getBytes(StandardCharsets.UTF_8);
        FullHttpResponse response = new DefaultFullHttpResponse(
                HttpVersion.HTTP_1_1, status, Unpooled.copiedBuffer(bytes));
        response.headers().set(HttpHeaderNames.CONTENT_TYPE, "text/plain; charset=UTF-8");
        response.headers().set(HttpHeaderNames.CONTENT_LENGTH, response.content().readableBytes());
        ctx.writeAndFlush(response).addListener(ChannelFutureListener.CLOSE);
    }

    @Override
    public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) {
        logger.error("HTTPS MITM 处理器异常", cause);
        ctx.close();
    }



}

