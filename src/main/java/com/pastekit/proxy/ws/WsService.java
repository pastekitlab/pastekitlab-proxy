package com.pastekit.proxy.ws;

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

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * WebSocket 服务
 * 支持接收消息、发送消息，提供同步和异步方法
 * 参照 Netty Channel 方式实现高性能访问
 */
public class WsService {
    
    private static final Logger logger = LoggerFactory.getLogger(WsService.class);
    
    private static volatile WsService instance;
    
    /**
     * WebSocket 客户端 Channel 组（线程安全）
     */
    private final ChannelGroup channelGroup = new DefaultChannelGroup(GlobalEventExecutor.INSTANCE);
    
    /**
     * JSON 序列化工具
     */
    private final ObjectMapper objectMapper = new ObjectMapper();
    
    /**
     * 异步发送线程池
     */
    private final ExecutorService asyncExecutor;
    
    /**
     * 已连接的客户端数量统计
     */
    private final AtomicInteger connectedClients = new AtomicInteger(0);
    
    /**
     * 待响应的消息映射表（eventId -> CompletableFuture）
     * 用于同步方法等待响应
     */
    private final Map<String, CompletableFuture<TrafficEvent>> pendingResponses = new ConcurrentHashMap<>();
    
    /**
     * 超时时间（毫秒）
     */
    private static final long DEFAULT_TIMEOUT_MS = 200L;
    
    private WsService() {
        // 创建固定大小的线程池用于异步操作
        this.asyncExecutor = Executors.newFixedThreadPool(
            Runtime.getRuntime().availableProcessors(),
            r -> {
                Thread thread = new Thread(r, "WsService-Worker");
                thread.setDaemon(true);
                return thread;
            }
        );
        logger.info("WebSocket 服务初始化完成，线程池大小：{}", Runtime.getRuntime().availableProcessors());
    }
    
    /**
     * 获取单例实例（懒汉式 + 双重检查锁）
     */
    public static WsService getInstance() {
        if (instance == null) {
            synchronized (WsService.class) {
                if (instance == null) {
                    instance = new WsService();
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
        
        // 清理该 Channel 相关的待响应消息
        pendingResponses.entrySet().removeIf(entry -> {
            CompletableFuture<TrafficEvent> future = entry.getValue();
            if (future.isDone()) {
                return true;
            }
            future.completeExceptionally(new IllegalStateException("Channel disconnected"));
            return true;
        });
        
        logger.info("WebSocket 客户端断开连接，当前连接数：{}", connectedClients.get());
    }
    
    // ==================== 异步方法 ====================
    
    /**
     * 异步发送 TrafficEvent（不等待响应）
     * 
     * @param event 要发送的事件
     * @return CompletableFuture<Boolean> 发送是否成功
     */
    public CompletableFuture<Boolean> sendAsync(TrafficEvent event) {
        CompletableFuture<Boolean> future = new CompletableFuture<>();
        
        asyncExecutor.submit(() -> {
            try {
                String jsonMessage = objectMapper.writeValueAsString(event);
                TextWebSocketFrame frame = new TextWebSocketFrame(jsonMessage);
                
                // 使用 AtomicInteger 来统计成功数量
                java.util.concurrent.atomic.AtomicInteger successCounter = new java.util.concurrent.atomic.AtomicInteger(0);
                java.util.concurrent.atomic.AtomicInteger totalCounter = new java.util.concurrent.atomic.AtomicInteger(0);
                
                for (Channel channel : channelGroup) {
                    if (!channel.isActive() || !channel.isWritable()) {
                        continue;
                    }
                    
                    totalCounter.incrementAndGet();
                    channel.writeAndFlush(frame.retainedDuplicate()).addListener(f -> {
                        if (f.isSuccess()) {
                            successCounter.incrementAndGet();
                        }
                    });
                }
                
                frame.release();
                
                // 等待所有写入完成（最多等待 100ms）
                Thread.sleep(100);
                
                logger.debug("异步发送 TrafficEvent 成功：eventId={}, 成功数={}/{}", 
                    event.getEventId(), successCounter.get(), totalCounter.get());
                future.complete(successCounter.get() > 0);
                
            } catch (JsonProcessingException e) {
                logger.error("序列化 TrafficEvent 失败：{}", event, e);
                future.complete(false);
            } catch (Exception e) {
                logger.error("异步发送 TrafficEvent 异常", e);
                future.complete(false);
            }
        });
        
        return future;
    }
    
    /**
     * 异步发送自定义消息（不等待响应）
     * 
     * @param message JSON 格式的消息
     * @return CompletableFuture<Boolean> 发送是否成功
     */
    public CompletableFuture<Boolean> sendAsync(String message) {
        CompletableFuture<Boolean> future = new CompletableFuture<>();
        
        asyncExecutor.submit(() -> {
            try {
                TextWebSocketFrame frame = new TextWebSocketFrame(message);
                channelGroup.writeAndFlush(frame).addListener(f -> {
                    future.complete(f.isSuccess());
                });
            } catch (Exception e) {
                logger.error("异步发送消息异常", e);
                future.complete(false);
            }
        });
        
        return future;
    }
    
    /**
     * 异步广播到所有客户端
     * 
     * @param event 要广播的事件
     */
    public void broadcastAsync(TrafficEvent event) {
        sendAsync(event);
    }
    
    // ==================== 同步方法 ====================
    
    /**
     * 同步发送 TrafficEvent 并等待响应（相同 eventId）
     * 超时时间：200ms
     * 
     * @param event 要发送的事件
     * @return Optional<TrafficEvent> 响应事件，超时返回空
     */
    public Optional<TrafficEvent> sendSync(TrafficEvent event) {
        return sendSync(event, DEFAULT_TIMEOUT_MS);
    }
    
    /**
     * 同步发送 TrafficEvent 并等待响应（相同 eventId）
     * 
     * @param event 要发送的事件
     * @param timeoutMs 超时时间（毫秒）
     * @return Optional<TrafficEvent> 响应事件，超时返回空
     */
    public Optional<TrafficEvent> sendSync(TrafficEvent event, long timeoutMs) {
        String eventId = event.getEventId();
        CompletableFuture<TrafficEvent> responseFuture = new CompletableFuture<>();
        
        // 注册待响应
        pendingResponses.put(eventId, responseFuture);
        
        try {
            // 发送消息
            Boolean sent = sendAsync(event).get(timeoutMs, TimeUnit.MILLISECONDS);
            
            if (!sent) {
                pendingResponses.remove(eventId);
                logger.warn("同步发送 TrafficEvent 失败：eventId={}", eventId);
                return Optional.empty();
            }
            
            // 等待响应（相同 eventId）
            logger.debug("等待响应：eventId={}, 超时={}ms", eventId, timeoutMs);
            TrafficEvent response = responseFuture.get(timeoutMs, TimeUnit.MILLISECONDS);
            
            logger.info("收到同步响应：eventId={}", eventId);
            return Optional.ofNullable(response);
            
        } catch (TimeoutException e) {
            logger.warn("同步发送超时：eventId={}, 超时={}ms", eventId, timeoutMs);
            return Optional.empty();
        } catch (Exception e) {
            logger.error("同步发送异常：eventId={}", eventId, e);
            return Optional.empty();
        } finally {
            pendingResponses.remove(eventId);
        }
    }
    
    /**
     * 同步发送自定义消息并等待响应
     * 
     * @param message JSON 格式的消息
     * @param eventId 事件 ID（用于匹配响应）
     * @param timeoutMs 超时时间（毫秒）
     * @return Optional<String> 响应消息，超时返回空
     */
    public Optional<String> sendSync(String message, String eventId, long timeoutMs) {
        CompletableFuture<TrafficEvent> responseFuture = new CompletableFuture<>();
        
        // 注册待响应
        pendingResponses.put(eventId, responseFuture);
        
        try {
            // 异步发送
            asyncExecutor.submit(() -> {
                try {
                    TextWebSocketFrame frame = new TextWebSocketFrame(message);
                    channelGroup.writeAndFlush(frame);
                } catch (Exception e) {
                    responseFuture.completeExceptionally(e);
                }
            });
            
            // 等待响应
            TrafficEvent response = responseFuture.get(timeoutMs, TimeUnit.MILLISECONDS);
            
            if (response != null) {
                try {
                    return Optional.of(objectMapper.writeValueAsString(response));
                } catch (JsonProcessingException e) {
                    logger.error("序列化响应失败", e);
                }
            }
            
            return Optional.empty();
            
        } catch (TimeoutException e) {
            logger.warn("同步发送超时：eventId={}, 超时={}ms", eventId, timeoutMs);
            return Optional.empty();
        } catch (Exception e) {
            logger.error("同步发送异常：eventId={}", eventId, e);
            return Optional.empty();
        } finally {
            pendingResponses.remove(eventId);
        }
    }
    
    // ==================== 响应处理 ====================
    
    /**
     * 处理收到的消息（由 WsFrameHandler 调用）
     * 优先使用 eventId 匹配，如果没有找到则尝试使用 requestId 匹配
     * 
     * @param event 收到的 TrafficEvent
     */
    public void handleReceivedEvent(TrafficEvent event) {
        String eventId = event.getEventId();
        String requestId = event.getRequestId();
        
        // 优先匹配 eventId
        if (eventId != null && pendingResponses.containsKey(eventId)) {
            CompletableFuture<TrafficEvent> future = pendingResponses.get(eventId);
            if (!future.isDone()) {
                logger.debug("匹配到待响应事件（eventId 匹配）：eventId={}", eventId);
                future.complete(event);
                return;
            }
        }
        
        // 如果 eventId 匹配失败，且存在 requestId，尝试用 requestId 查找
        if (requestId != null && !requestId.equals(eventId)) {
            // 遍历所有待响应的请求，查找匹配的 requestId
            for (Map.Entry<String, CompletableFuture<TrafficEvent>> entry : pendingResponses.entrySet()) {
                String pendingEventId = entry.getKey();
                CompletableFuture<TrafficEvent> future = entry.getValue();
                
                if (future.isDone()) {
                    continue;
                }
                
                // 检查 pendingEventId 是否等于 requestId
                if (pendingEventId.equals(requestId)) {
                    logger.debug("匹配到待响应事件（requestId 匹配）：requestId={}", requestId);
                    future.complete(event);
                    return;
                }
            }
        }
        
        logger.trace("未找到匹配的待响应事件：eventId={}, requestId={}", eventId, requestId);
    }
    
    /**
     * 处理收到的自定义消息
     * 
     * @param eventId 事件 ID
     * @param message 消息内容
     */
    public void handleReceivedMessage(String eventId, String message) {
        if (eventId != null && pendingResponses.containsKey(eventId)) {
            CompletableFuture<TrafficEvent> future = pendingResponses.get(eventId);
            if (!future.isDone()) {
                try {
                    TrafficEvent event = objectMapper.readValue(message, TrafficEvent.class);
                    future.complete(event);
                } catch (Exception e) {
                    future.completeExceptionally(e);
                }
            }
        }
    }
    
    // ==================== 工具方法 ====================
    
    /**
     * 获取当前连接的客户端数量
     */
    public int getConnectedClients() {
        return connectedClients.get();
    }
    
    /**
     * 获取所有连接的 Channel
     */
    public List<Channel> getChannels() {
        List<Channel> channels = new ArrayList<>();
        for (Channel channel : channelGroup) {
            if (channel.isActive()) {
                channels.add(channel);
            }
        }
        return channels;
    }
    
    /**
     * 关闭所有连接并释放资源
     */
    public void shutdown() {
        logger.info("正在关闭 WebSocket 服务...");
        
        try {
            channelGroup.close().syncUninterruptibly();
            logger.info("所有 WebSocket 连接已关闭");
        } catch (Exception e) {
            logger.error("关闭 ChannelGroup 失败", e);
        }
        
        // 取消所有待响应的 Future
        pendingResponses.values().forEach(f -> 
            f.completeExceptionally(new IllegalStateException("Service shutting down"))
        );
        pendingResponses.clear();
        
        asyncExecutor.shutdown();
        while (!asyncExecutor.isTerminated()) {
            try {
                asyncExecutor.awaitTermination(5, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        
        logger.info("WebSocket 服务已完全关闭");
    }
}
