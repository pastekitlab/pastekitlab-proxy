package com.pastekit.proxy.broadcaster;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.pastekit.proxy.dto.TrafficEvent;
import io.netty.channel.Channel;
import io.netty.channel.group.ChannelGroup;
import io.netty.channel.group.DefaultChannelGroup;
import io.netty.handler.codec.http.websocketx.TextWebSocketFrame;
import io.netty.util.concurrent.GlobalEventExecutor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 流量事件广播器（单例）
 * 负责管理所有 WebSocket 客户端连接并广播流量事件
 * 线程安全设计，使用独立的线程池处理异步广播
 */
public class TrafficEventBroadcaster {
    
    private static final Logger logger = LoggerFactory.getLogger(TrafficEventBroadcaster.class);
    
    private static volatile TrafficEventBroadcaster instance;
    
    /**
     * WebSocket 客户端 Channel 组（线程安全）
     */
    private final ChannelGroup channelGroup = new DefaultChannelGroup(GlobalEventExecutor.INSTANCE);
    
    /**
     * JSON 序列化工具
     */
    private final ObjectMapper objectMapper = new ObjectMapper();
    
    /**
     * 异步广播线程池（独立于 Netty EventLoop）
     */
    private final ExecutorService broadcastExecutor;
    
    /**
     * 已连接的客户端数量统计
     */
    private final AtomicInteger connectedClients = new AtomicInteger(0);
    
    /**
     * 最大 Body 长度限制（1MB），防止 OOM
     */
    private static final int MAX_BODY_LENGTH = 1024 * 1024;
    
    /**
     * 背压阈值：当未发送消息超过此值时暂停写入
     */
    private static final long BACKPRESSURE_THRESHOLD = 10 * 1024 * 1024; // 10MB
    
    /**
     * 域名过滤列表（线程安全）
     * 用于过滤需要广播的流量事件
     */
    private final Set<String> domainFilter = ConcurrentHashMap.newKeySet();
    
    /**
     * Mock URL 列表（线程安全）
     * 用于指定哪些 URL 需要进行 mock 判断
     */
    private final Set<String> mockUrls = ConcurrentHashMap.newKeySet();
    
    private TrafficEventBroadcaster() {
        // 创建固定大小的线程池用于异步广播
        this.broadcastExecutor = Executors.newFixedThreadPool(
            Runtime.getRuntime().availableProcessors(),
            r -> {
                Thread thread = new Thread(r, "TrafficBroadcaster-Worker");
                thread.setDaemon(true);
                return thread;
            }
        );
        logger.info("流量广播器初始化完成，线程池大小：{}", Runtime.getRuntime().availableProcessors());
    }
    
    /**
     * 获取单例实例（懒汉式 + 双重检查锁）
     */
    public static TrafficEventBroadcaster getInstance() {
        if (instance == null) {
            synchronized (TrafficEventBroadcaster.class) {
                if (instance == null) {
                    instance = new TrafficEventBroadcaster();
                }
            }
        }
        return instance;
    }
    
    /**
     * 添加 WebSocket 客户端 Channel
     */
    public void addChannel(Channel channel) {
        channelGroup.add(channel);
        connectedClients.incrementAndGet();
        logger.info("WebSocket 客户端已连接，当前连接数：{}", connectedClients.get());
    }
    
    /**
     * 移除 WebSocket 客户端 Channel
     */
    public void removeChannel(Channel channel) {
        channelGroup.remove(channel);
        connectedClients.decrementAndGet();
        logger.info("WebSocket 客户端断开连接，当前连接数：{}", connectedClients.get());
    }
    
    /**
     * 广播流量事件到所有连接的客户端（异步非阻塞）
     * 使用背压机制防止慢消费者拖垮代理服务器
     */
    public void broadcast(TrafficEvent event) {
        // 如果设置了域名过滤，检查是否需要过滤
        if(domainFilter.isEmpty()){
            return;
        }
        if (!domainFilter.isEmpty()) {
            String url = event.getUrl();
            if (url == null || !shouldBroadcast(url)) {
                logger.debug("根据域名过滤规则跳过广播：{}", url);
                return;
            }
        }
        
        broadcastExecutor.submit(() -> {
            try {
                String jsonMessage = objectMapper.writeValueAsString(event);
                TextWebSocketFrame frame = new TextWebSocketFrame(jsonMessage);
                
                int successCount = 0;
                int skippedCount = 0;
                
                for (Channel channel : channelGroup) {
                    if (!channel.isActive() || !channel.isWritable()) {
                        // 跳过不可写或非活跃的 Channel
                        skippedCount++;
                        logger.debug("跳过不可写的 Channel: {}", channel.id());
                        continue;
                    }
                    
                    channel.writeAndFlush(frame.retainedDuplicate()).addListener(future -> {
                        if (!future.isSuccess()) {
                            logger.error("发送消息到客户端失败：{}", future.cause());
                        }
                    });
                }
                
                frame.release();
                
                if (skippedCount > 0) {
                    logger.debug("本次广播：成功={}, 跳过={}", 
                        channelGroup.size() - skippedCount, skippedCount);
                }
                
            } catch (JsonProcessingException e) {
                logger.error("序列化 TrafficEvent 失败：{}", event, e);
            } catch (Exception e) {
                logger.error("广播流量事件时发生异常", e);
            }
        });
    }
    
    /**
     * 广播自定义消息
     */
    public void broadcastMessage(String message) {
        broadcastExecutor.submit(() -> {
            try {
                TextWebSocketFrame frame = new TextWebSocketFrame(message);
                channelGroup.writeAndFlush(frame).addListener(future -> {
                    if (!future.isSuccess()) {
                        logger.error("广播自定义消息失败", future.cause());
                    }
                });
            } catch (Exception e) {
                logger.error("广播自定义消息异常", e);
            }
        });
    }
    
    /**
     * 获取当前连接的客户端数量
     */
    public int getConnectedClients() {
        return connectedClients.get();
    }
    
    /**
     * 关闭所有连接并释放资源
     */
    public void shutdown() {
        logger.info("正在关闭流量广播器...");
        
        try {
            channelGroup.close().syncUninterruptibly();
            logger.info("所有 WebSocket 连接已关闭");
        } catch (Exception e) {
            logger.error("关闭 ChannelGroup 失败", e);
        }
        
        broadcastExecutor.shutdown();
        while (!broadcastExecutor.isTerminated()) {
            try {
                broadcastExecutor.awaitTermination(5, java.util.concurrent.TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        
        logger.info("流量广播器已完全关闭");
    }
    
    /**
     * 截断过大的 Body 内容，防止 OOM
     */
    public static String truncateBodyIfNeeded(String body, String contentType) {
        if (body == null || body.isEmpty()) {
            return body;
        }
        
        // 如果是二进制内容（图片、视频等），进行 Base64 编码并检查大小
        boolean isBinary = isBinaryContentType(contentType);
        
        if (body.length() > MAX_BODY_LENGTH) {
            logger.debug("Body 内容过大 ({} bytes)，截断至 {} bytes", body.length(), MAX_BODY_LENGTH);
            return body.substring(0, MAX_BODY_LENGTH) + "\n[TRUNCATED]";
        }
        
        return body;
    }
    
    /**
     * 判断是否为二进制内容类型
     */
    private static boolean isBinaryContentType(String contentType) {
        if (contentType == null) {
            return false;
        }
        
        return contentType.contains("image/") ||
               contentType.contains("video/") ||
               contentType.contains("audio/") ||
               contentType.contains("application/octet-stream") ||
               contentType.contains("font/");
    }
    
    /**
     * 判断 URL 是否应该被广播（根据域名过滤）
     */
    private boolean shouldBroadcast(String url) {
        if (url == null || url.isEmpty()) {
            return true; // URL 为空，默认广播
        }
        
        // 如果过滤列表为空，广播所有
        if (domainFilter.isEmpty()) {
            return true;
        }
        
        // 提取 URL 中的域名
        try {
            java.net.URI uri = new java.net.URI(url);
            String host = uri.getHost();
            
            if (host == null) {
                return true; // 无法提取主机名，默认广播
            }
            
            // 检查是否在过滤列表中（支持后缀匹配）
            for (String filterDomain : domainFilter) {
                if (host.equals(filterDomain) || host.endsWith("." + filterDomain)) {
                    return true; // 匹配成功，需要广播
                }
            }
            
            // 不在过滤列表中
            return false;
        } catch (Exception e) {
            logger.debug("解析 URL 失败：{}, 默认广播", url, e);
            return true;
        }
    }
    
    /**
     * 设置域名过滤列表
     */
    public void setDomainFilter(java.util.List<String> domains) {
        if (domains == null || domains.isEmpty()) {
            domainFilter.clear();
            logger.info("已清空域名过滤列表");
        } else {
            domainFilter.clear();
            domainFilter.addAll(domains);
            logger.info("已设置域名过滤列表，共 {} 个域名：{}", domains.size(), domains);
        }
    }
    
    /**
     * 添加域名到过滤列表
     */
    public void addDomainFilter(String domain) {
        if (domain != null && !domain.isEmpty()) {
            domainFilter.add(domain);
            logger.debug("添加域名过滤：{}", domain);
        }
    }
    
    /**
     * 清空域名过滤列表
     */
    public void clearDomainFilter() {
        domainFilter.clear();
        logger.info("已清空域名过滤列表");
    }
    
    /**
     * 设置 Mock URL 列表
     */
    public void setMockUrls(java.util.List<String> urls) {
        if (urls == null || urls.isEmpty()) {
            mockUrls.clear();
            logger.info("已清空 Mock URL 列表");
        } else {
            mockUrls.clear();
            mockUrls.addAll(urls);
            logger.info("已设置 Mock URL 列表，共 {} 个 URL：{}", urls.size(), urls);
        }
    }
    
    /**
     * 添加 URL 到 Mock 列表
     */
    public void addMockUrl(String url) {
        if (url != null && !url.isEmpty()) {
            mockUrls.add(url);
            logger.debug("添加 Mock URL: {}", url);
        }
    }
    
    /**
     * 清空 Mock URL 列表
     */
    public void clearMockUrls() {
        mockUrls.clear();
        logger.info("已清空 Mock URL 列表");
    }
    
    /**
     * 获取当前的 Mock URL 列表
     */
    public Set<String> getMockUrls() {
        return new java.util.HashSet<>(mockUrls);
    }
    
    /**
     * 判断 URL 是否需要进行 Mock
     * 只比较域名部分，忽略 path
     */
    public boolean shouldCheckMock(String url) {
        if (url == null || url.isEmpty()) {
            return false;
        }
        
        // 如果 Mock URL 列表为空，不进行 Mock
        if (mockUrls.isEmpty()) {
            return false;
        }
        
        // 提取 URL 中的域名部分
        String host = extractHost(url);
        if (host == null) {
            logger.debug("无法从 URL 中提取主机名：{}", url);
            return false;
        }
        
        // 检查域名是否在 Mock 列表中（支持完全匹配和后缀匹配）
        for (String mockUrl : mockUrls) {
            // 也提取 mockUrl 的主机名
            String mockHost = extractHost(mockUrl);
            if (mockHost == null) {
                // 如果 mockUrl 不是完整 URL，直接当作域名匹配
                mockHost = mockUrl;
            }
            
            if (host.equals(mockHost) || host.endsWith("." + mockHost)) {
                logger.debug("URL 域名匹配 Mock 规则：{} -> {}", host, mockHost);
                return true;
            }
        }
        
        return false;
    }
    
    /**
     * 从 URL 中提取主机名
     * @param url 完整 URL
     * @return 主机名，如果解析失败返回 null
     */
    private String extractHost(String url) {
        if (url == null || url.isEmpty()) {
            return null;
        }
        
        try {
            java.net.URI uri = new java.net.URI(url);
            return uri.getHost();
        } catch (Exception e) {
            // URI 解析失败，尝试手动提取
            try {
                // 去除协议头
                String withoutProtocol = url.replaceAll("^https?://", "");
                // 取第一个斜杠之前的部分
                int slashIndex = withoutProtocol.indexOf('/');
                if (slashIndex > 0) {
                    withoutProtocol = withoutProtocol.substring(0, slashIndex);
                }
                // 去除端口号
                int portIndex = withoutProtocol.indexOf(':');
                if (portIndex > 0) {
                    withoutProtocol = withoutProtocol.substring(0, portIndex);
                }
                return withoutProtocol;
            } catch (Exception ex) {
                logger.warn("提取主机名失败：{}", url, ex);
                return null;
            }
        }
    }
    
    /**
     * 获取当前的域名过滤列表
     */
    public Set<String> getDomainFilter() {
        return new java.util.HashSet<>(domainFilter);
    }
}
