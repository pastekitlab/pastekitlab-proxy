package com.pastekit.proxy;

import com.pastekit.proxy.broadcaster.TrafficEventBroadcaster;
import com.pastekit.proxy.cert.DynamicCertManager;
import com.pastekit.proxy.handler.ProxyInitializer;
import com.pastekit.proxy.interceptor.InterceptorChain;
import com.pastekit.proxy.interceptor.TrafficBroadcastInterceptor;
import com.pastekit.proxy.ws.WsServerInitializer;
import io.netty.bootstrap.ServerBootstrap;
import io.netty.channel.ChannelFuture;
import io.netty.channel.ChannelOption;
import io.netty.channel.EventLoopGroup;
import io.netty.channel.nio.NioEventLoopGroup;
import io.netty.channel.socket.nio.NioServerSocketChannel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.util.concurrent.TimeUnit;

/**
 * 智能代理服务器（带 WebSocket 广 broadcast）
 * 同时启动 HTTP/HTTPS 代理端口和 WebSocket 服务端口
 */
public class SmartProxyWithWsServer {
    
    private static final Logger logger = LoggerFactory.getLogger(SmartProxyWithWsServer.class);
    
    /**
     * 代理服务器端口（默认 8888）
     */
    private final int proxyPort;
    
    /**
     * WebSocket 服务器端口（默认 8889）
     */
    private final int wsPort;
    
    /**
     * CA 证书路径
     */
    private final String caCertPath;
    
    /**
     * CA 私钥路径
     */
    private final String caKeyPath;
    
    /**
     * CA 私钥密码
     */
    private final String keyPassword;
    
    private EventLoopGroup bossGroup;
    private EventLoopGroup workerGroup;
    private EventLoopGroup clientGroup;
    private EventLoopGroup wsBossGroup;
    private EventLoopGroup wsWorkerGroup;
    
    public SmartProxyWithWsServer(int proxyPort, int wsPort, 
                                   String caCertPath, String caKeyPath, String keyPassword) {
        this.proxyPort = proxyPort;
        this.wsPort = wsPort;
        this.caCertPath = caCertPath;
        this.caKeyPath = caKeyPath;
        this.keyPassword = keyPassword;
    }
    
    /**
     * 启动代理服务
     */
    public void start() throws Exception {
        // 验证证书文件
        validateCertificateFiles();
        
        // 初始化证书管理器
        logger.info("正在初始化证书管理器...");
        DynamicCertManager certManager = new DynamicCertManager(caCertPath, caKeyPath, keyPassword);
        
        // 初始化拦截器链
        InterceptorChain interceptorChain = new InterceptorChain();
        
        // 添加流量广播拦截器
        TrafficBroadcastInterceptor broadcastInterceptor = new TrafficBroadcastInterceptor();
        interceptorChain.addInterceptor(broadcastInterceptor);
        
        // 可以添加更多自定义拦截器
        // interceptorChain.addInterceptor(new CustomInterceptor());
        
        logger.info("拦截器链初始化完成，共 {} 个拦截器", interceptorChain.size());
        
        // 启动 HTTP/HTTPS 代理服务器
        ChannelFuture proxyFuture = startProxyServer(certManager, interceptorChain);

        // 启动 WebSocket 服务器
        startWebSocketServer();

        logger.info("===========================================");
        logger.info("代理服务器启动成功！");
        logger.info("HTTP/HTTPS 代理端口：{}", proxyPort);
        logger.info("WebSocket 服务端口：{}", wsPort);
        logger.info("WebSocket 连接地址：ws://localhost:{}/ws", wsPort);
        logger.info("===========================================");
        
        // 等待服务器关闭
        proxyFuture.channel().closeFuture().sync();
    }
    
    /**
     * 启动 HTTP/HTTPS 代理服务器
     */
    private ChannelFuture startProxyServer(DynamicCertManager certManager, InterceptorChain interceptorChain) throws Exception {
        bossGroup = new NioEventLoopGroup(1);
        workerGroup = new NioEventLoopGroup();
        clientGroup = new NioEventLoopGroup();

        ServerBootstrap bootstrap = new ServerBootstrap();
        bootstrap.group(bossGroup, workerGroup)
                .channel(NioServerSocketChannel.class)
                .childHandler(new ProxyInitializer(certManager, interceptorChain, clientGroup))
                .option(ChannelOption.SO_BACKLOG, 128)
                .childOption(ChannelOption.SO_KEEPALIVE, true)
                .childOption(ChannelOption.TCP_NODELAY, true);
        
        ChannelFuture future = bootstrap.bind(proxyPort).sync();
        logger.info("HTTP/HTTPS 代理服务器已绑定到端口 {}", proxyPort);
        return future;
    }
    
    /**
     * 启动 WebSocket 服务器
     */
    private  void startWebSocketServer() throws Exception {
        wsBossGroup = new NioEventLoopGroup(1);
        wsWorkerGroup = new NioEventLoopGroup();
        
        ServerBootstrap bootstrap = new ServerBootstrap();
        bootstrap.group(wsBossGroup, wsWorkerGroup)
                .channel(NioServerSocketChannel.class)
                .childHandler(new WsServerInitializer())
                .option(ChannelOption.SO_BACKLOG, 128)
                .childOption(ChannelOption.SO_KEEPALIVE, true)
                .childOption(ChannelOption.TCP_NODELAY, true);
        
        ChannelFuture future = bootstrap.bind(wsPort).sync();
        logger.info("WebSocket 服务器已绑定到端口 {}", wsPort);
    }


    /**
     * 验证证书文件是否存在
     */
    private void validateCertificateFiles() {
        File caCertFile = new File(caCertPath);
        File caKeyFile = new File(caKeyPath);
        
        if (!caCertFile.exists()) {
            throw new IllegalArgumentException("CA 证书文件不存在：" + caCertPath);
        }
        
        if (!caKeyFile.exists()) {
            throw new IllegalArgumentException("CA 私钥文件不存在：" + caKeyPath);
        }
        
        logger.info("证书文件验证通过");
    }
    
    /**
     * 关闭所有服务
     */
    public void shutdown() {
        logger.info("正在关闭代理服务器...");
        
        // 关闭 WebSocket 广播器
        try {
            TrafficEventBroadcaster.getInstance().shutdown();
        } catch (Exception e) {
            logger.error("关闭广播器失败", e);
        }
        
        // 优雅关闭 EventLoopGroups
        long quietPeriod = 5;
        long timeout = 10;
        
        if (bossGroup != null) {
            bossGroup.shutdownGracefully(quietPeriod, timeout, TimeUnit.SECONDS);
        }
        if (workerGroup != null) {
            workerGroup.shutdownGracefully(quietPeriod, timeout, TimeUnit.SECONDS);
        }
        if (clientGroup != null) {
            clientGroup.shutdownGracefully(quietPeriod, timeout, TimeUnit.SECONDS);
        }
        if (wsBossGroup != null) {
            wsBossGroup.shutdownGracefully(quietPeriod, timeout, TimeUnit.SECONDS);
        }
        if (wsWorkerGroup != null) {
            wsWorkerGroup.shutdownGracefully(quietPeriod, timeout, TimeUnit.SECONDS);
        }
        
        logger.info("代理服务器已完全关闭");
    }
    
    /**
     * 主方法 - 启动示例
     */
    public static void main(String[] args) {
        // 配置参数
        int proxyPort = 8888;
        int wsPort = 8889;

        // CA 证书路径（优先使用用户目录下的默认路径）
        String defaultCaCertPath = System.getProperty("user.home") + "/.pastekit/pastekit-ca.crt";
        String defaultCaKeyPath = System.getProperty("user.home") + "/.pastekit/pastekit-ca.p12";
        String keyPassword = "changeit";
        
        // 检查默认路径是否存在
        File defaultCertFile = new File(defaultCaCertPath);
        File defaultKeyFile = new File(defaultCaKeyPath);
        
        String caCertPath;
        String caKeyPath;
        
        if (defaultCertFile.exists() && defaultKeyFile.exists()) {
            // 使用默认路径
            caCertPath = defaultCaCertPath;
            caKeyPath = defaultCaKeyPath;
            logger.info("使用默认 CA 证书路径：{}", caCertPath);
        } else {
            // 尝试当前目录
            caCertPath = "ca.crt";
            caKeyPath = "ca.p12";
            
            if (!new File(caCertPath).exists() || !new File(caKeyPath).exists()) {
                logger.error("===========================================");
                logger.error("错误：CA 证书文件不存在！");
                logger.error("");
                logger.error("请先运行以下命令生成 CA 证书：");
                logger.error("  cd scripts && ./generate-ca.sh");
                logger.error("");
                logger.error("或者将证书文件放到以下位置：");
                logger.error("  {}", defaultCaCertPath);
                logger.error("  {}", defaultCaKeyPath);
                logger.error("");
                logger.error("也可以将证书文件复制到项目根目录：");
                logger.error("  ca.crt");
                logger.error("  ca.p12");
                logger.error("===========================================");
                System.exit(1);
                return;
            }
        }
        
        try {

//            new SmartProxyWithWsServer(proxyPort, wsPort, caCertPath, caKeyPath, keyPassword).startWebSocketServer();
            SmartProxyWithWsServer server = new SmartProxyWithWsServer(
                proxyPort, wsPort, caCertPath, caKeyPath, keyPassword);
            server.start();
        } catch (Exception e) {
            logger.error("启动代理服务器失败", e);
            System.exit(1);
        }
    }
}
