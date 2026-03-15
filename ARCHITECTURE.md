# PasteKit Proxy - 智能 HTTP/HTTPS 代理服务器

## 项目概述

这是一个**高性能、插件化的 Java HTTP/HTTPS 代理服务器**，集成了 WebSocket 广播中心，专为 AI 数据中间件场景设计。

## 核心特性

### 1. HTTP/HTTPS 代理核心
- ✅ 基于 Netty 4.1.101 构建异步非阻塞代理
- ✅ 支持 HTTP CONNECT 方法处理 HTTPS 流量隧道
- ✅ MITM (中间人攻击) 支持，动态生成服务器证书解密 HTTPS 流量
- ✅ 完整的 Header、Body 和 Chunked 传输编码支持

### 2. WebSocket 广播中心
- ✅ 嵌入式 WebSocket 服务器（独立端口）
- ✅ 实时将流量数据推送给所有连接的客户端
- ✅ 线程安全的连接管理（使用 ChannelGroup）
- ✅ 心跳机制自动剔除死连接
- ✅ 背压处理防止慢消费者拖垮代理

### 3. 插件化拦截器链
- ✅ 责任链模式实现
- ✅ 支持自定义拦截器（ onRequest/onResponse）
- ✅ 异步非阻塞处理
- ✅ 线程安全（CopyOnWriteArrayList）

## 架构图

```
┌─────────────┐
│   Client    │
│  (Browser)  │
└──────┬──────┘
       │
       │ HTTP/HTTPS
       ▼
┌─────────────────────────────────────────────────────────┐
│              SmartProxyWithWsServer                     │
│  ┌─────────────────────────────────────────────────┐   │
│  │  Port 8888: HTTP/HTTPS Proxy                    │   │
│  │  ┌──────────────────────────────────────────┐  │   │
│  │  │  ProxyInitializer                        │  │   │
│  │  │  ├─ HttpServerCodec                      │  │   │
│  │  │  ├─ HttpContentDecompressor              │  │   │
│  │  │  └─ HttpProxyHandler / HttpsMitmHandler  │  │   │
│  │  └──────────────────────────────────────────┘  │   │
│  │                    │                            │   │
│  │                    ▼                            │   │
│  │  ┌──────────────────────────────────────────┐  │   │
│  │  │  InterceptorChain                        │  │   │
│  │  │  ├─ TrafficBroadcastInterceptor          │  │   │
│  │  │  └─ Custom Interceptors...               │  │   │
│  │  └──────────────────────────────────────────┘  │   │
│  └─────────────────────────────────────────────────┘   │
│                          │                              │
│                          │ Broadcast (Async)           │
│                          ▼                              │
│  ┌─────────────────────────────────────────────────┐   │
│  │  Port 8889: WebSocket Server                   │   │
│  │  ┌──────────────────────────────────────────┐  │   │
│  │  │  WsServerInitializer                     │  │   │
│  │  │  ├─ HttpServerCodec                      │  │   │
│  │  │  ├─ WebSocketServerProtocolHandler       │  │   │
│  │  │  └─ WsFrameHandler                       │  │   │
│  │  └──────────────────────────────────────────┘  │   │
│  │                    │                            │   │
│  │                    ▼                            │   │
│  │  ┌──────────────────────────────────────────┐  │   │
│  │  │  TrafficEventBroadcaster                 │  │   │
│  │  │  └─ ChannelGroup (WS Clients)            │  │   │
│  │  └──────────────────────────────────────────┘  │   │
│  └─────────────────────────────────────────────────┘   │
└─────────────────────────────────────────────────────────┘
                         │
                         │ WebSocket (ws://localhost:8889/ws)
                         ▼
                ┌─────────────────┐
                │  External WS    │
                │  AI Clients     │
                └─────────────────┘
```

## 数据流向

1. **Client → Proxy**: 浏览器发送 HTTP/HTTPS 请求到代理端口 (8888)
2. **Proxy Processing**: 
   - HTTP: 直接转发到远程服务器
   - HTTPS: 通过 MITM 解密获取明文
3. **Interceptor Chain**: 拦截器处理明文数据
4. **WebSocket Broadcast**: TrafficBroadcastInterceptor 将流量事件异步广播
5. **External AI Client**: 外部分析工具通过 WebSocket 接收实时流量

## Maven 依赖

已在 pom.xml 中配置：
- **Netty 4.1.101.Final** - 核心网络框架
- **Bouncy Castle 1.77** - 证书生成和加密
- **Jackson 2.16.1** - JSON 序列化
- **SLF4J + Logback** - 日志框架

## 核心类说明

### 1. DTO 定义 - `TrafficEvent.java`
标准化传输给 WebSocket 客户端的数据格式：
- eventId, type, direction
- url, method, statusCode
- headers (Map), body (String)
- timestamp, latency, contentType

### 2. 广播器单例 - `TrafficEventBroadcaster.java`
- 使用 `DefaultChannelGroup` 管理所有 WS 客户端
- 独立线程池异步广播，不阻塞代理主线程
- 自动检查 channel 可写性，实现简单背压
- 最大 Body 长度限制 (1MB)，防止 OOM

### 3. WebSocket 服务器 - `WsServerInitializer.java` & `WsFrameHandler.java`
- 路径：`/ws`
- 支持心跳检测（60 秒空闲超时）
- 自动注册/注销连接到广播器
- 预留双向通信接口（可扩展指令处理）

### 4. 拦截器 - `TrafficBroadcastInterceptor.java`
- 将 HTTP 请求/响应转换为 TrafficEvent
- 异步广播到所有 WS 客户端
- 自动处理大文件（截断或 Base64 编码）

### 5. 代理处理器
- **HttpProxyHandler**: 处理普通 HTTP 转发
- **HttpsMitmHandler**: 处理 HTTPS CONNECT，建立 SSL 隧道
- **DynamicCertManager**: 动态生成域名证书并缓存

### 6. 示例拦截器 - `AiAnalysisInterceptor.java`
演示如何实现自定义拦截器：
- 打印请求 URL 和响应状态码
- 统计请求/响应数量
- 可扩展复杂分析逻辑

## 快速开始

### 1. 生成 CA 证书

```bash
cd scripts
./generate-ca.sh
```

这会生成：
- `~/.pastekit/pastekit-ca.crt` (CA 证书)
- `~/.pastekit/pastekit-ca.p12` (CA 私钥，密码：changeit)

**重要**：需要将 CA 证书导入到浏览器和操作系统的受信任根证书颁发机构。

### 2. 启动代理服务器

```java
public class SmartProxyWithWsServer {
    public static void main(String[] args) {
        int proxyPort = 8888;
        int wsPort = 8889;
        String caCertPath = System.getProperty("user.home") + "/.pastekit/pastekit-ca.crt";
        String caKeyPath = System.getProperty("user.home") + "/.pastekit/pastekit-ca.p12";
        String keyPassword = "changeit";
        
        SmartProxyWithWsServer server = new SmartProxyWithWsServer(
            proxyPort, wsPort, caCertPath, caKeyPath, keyPassword);
        server.start();
    }
}
```

### 3. 添加自定义拦截器

```java
// 在启动时添加
interceptorChain.addInterceptor(new AiAnalysisInterceptor());
// 或实现自己的 ProxyInterceptor 接口
```

### 4. 连接 WebSocket 客户端

```java
// 使用提供的 WebSocketClientExample
WebSocketClientExample client = new WebSocketClientExample("localhost", 8889);
client.connect();

// 或使用任何 WebSocket 客户端库
// ws://localhost:8889/ws
```

## 配置说明

### 端口配置
- **proxyPort**: 8888 (HTTP/HTTPS 代理)
- **wsPort**: 8889 (WebSocket 服务)

### 性能参数
- **MAX_BODY_LENGTH**: 1MB (WebSocket 消息体限制)
- **BACKPRESSURE_THRESHOLD**: 10MB (背压阈值)
- **IDLE_TIMEOUT**: 60 秒 (WebSocket 空闲超时)

### 证书参数
- **certValidityDays**: 365 天 (动态证书有效期)
- **cacheExpiryMillis**: 24 小时 (证书缓存过期时间)

## 线程安全保证

1. **InterceptorChain**: 使用 CopyOnWriteArrayList
2. **ChannelGroup**: Netty 内置线程安全
3. **广播线程池**: 独立 EventExecutor，与代理 IO 线程分离
4. **证书缓存**: ConcurrentHashMap

## 异常处理

- 连接重置、SSL 握手失败等网络异常已优雅处理
- 单个拦截器失败不影响后续执行
- WebSocket 客户端断开自动从广播器移除

## 扩展点

1. **自定义拦截器**: 实现 `ProxyInterceptor` 接口
2. **双向通信**: 在 `WsFrameHandler.handleMessage()` 中添加指令解析
3. **Mock 规则引擎**: 实现接口调用逻辑
4. **数据存储**: 在拦截器中写入数据库或消息队列

## 注意事项

⚠️ **重要提示**：
1. 妥善保管 CA 私钥，不要泄露
2. 仅用于合法的开发测试环境
3. 生产环境需要更严格的安全措施
4. 浏览器必须信任 CA 证书才能正常访问 HTTPS 网站

## 下一步

- [ ] 实现 Mock 规则引擎
- [ ] 添加流量录制和回放功能
- [ ] 集成 AI 分析服务
- [ ] 支持 WebSocket 协议升级转发
- [ ] 添加管理界面和统计指标
