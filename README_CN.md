# PasteKit HTTP/HTTPS 代理 - 完整使用指南

## 🎯 项目概述

这是一个高性能的 HTTP/HTTPS 中间人（MITM）代理服务器，可以拦截和分析手机或其他设备的网络流量。特别适合：
- 网络调试和分析
- API 接口测试
- HTTPS 流量监控
- 实时流量广播（WebSocket）

## 🔧 快速开始

### 前置条件
- Java 11+
- Maven 3.6+
- macOS（或其他 Unix-like 系统）

### 最简单的启动方式

```bash
cd /Users/66mu/IdeaProjects/pastekit-proxy
chmod +x start-proxy.sh
./start-proxy.sh
```

脚本会自动：
- 获取本机 IP 地址
- 编译项目
- 启动代理服务器
- 显示配置信息

### 手动启动

```bash
cd /Users/66mu/IdeaProjects/pastekit-proxy

# 方式 1: 直接使用 Maven 运行
mvn exec:java -Dexec.mainClass="com.pastekit.proxy.SmartProxyWithWsServer" \
    -Dexec.classpathScope=compile

# 方式 2: 先打包后运行
mvn clean package -DskipTests
java -jar target/pastekit-proxy-1.0-SNAPSHOT.jar
```

## 📱 手机配置

### 获取电脑 IP 地址

```bash
# macOS
ifconfig en0 | grep "inet " | awk '{print $2}'

# 或者
ipconfig getifaddr en0
```

输出例如：`192.168.1.100`

### iPhone 配置步骤

1. **连接 WiFi**
   - 设置 → WiFi → 选择你的 WiFi 网络

2. **配置代理**
   - 点击 WiFi 网络名称旁的 "ⓘ"
   - 向下滚动到 "代理" 部分
   - 选择 "配置代理" → "手动"
   - 服务器：输入电脑 IP（如 192.168.1.100）
   - 端口：输入 8888
   - 点击 "存储"

3. **信任证书**（仅 HTTPS 需要）
   - 用 Safari 访问 `http://192.168.1.100:8888`
   - 下载并安装 CA 证书
   - 设置 → 通用 → VPN 与设备管理 → 信任证书

### Android 配置步骤

1. **连接 WiFi**
   - 设置 → WiFi → 长按已连接网络 → 修改

2. **配置代理**
   - 高级选项 → 代理 → 手动
   - 代理服务器：电脑 IP
   - 代理端口：8888
   - 保存

3. **信任证书**（仅 HTTPS 需要）
   - 用浏览器访问 `http://192.168.1.100:8888`
   - 下载证书文件
   - 设置 → 安全 → 加密与凭据 → 安装证书

## 🌐 服务端口

- **8888**: HTTP/HTTPS 代理端口（必需）
- **8889**: WebSocket 服务端口（用于实时流量广播）

## 📊 功能特性

### HTTP 代理
- ✅ 支持 HTTP/1.1 请求转发
- ✅ 自动处理 Header 和 Body
- ✅ 支持 Chunked 传输编码

### HTTPS 代理 (MITM)
- ✅ 拦截 CONNECT 隧道请求
- ✅ 动态生成服务器证书
- ✅ 解密 HTTPS 流量（明文拦截）
- ✅ SSL/TLS 1.2+ 支持

### 流量分析
- ✅ 拦截器链（Interceptor Chain）
- ✅ 实时流量广播（WebSocket）
- ✅ JSON 格式流量事件
- ✅ 支持自定义拦截器

## 🔍 日志分析

### 启动日志示例

```
代理服务器启动成功！
HTTP/HTTPS 代理端口：8888
WebSocket 服务端口：8889
```

### 请求处理日志示例

```
DEBUG - 代理通道初始化完成
DEBUG - 检测到 HTTPS CONNECT 请求，动态添加 HttpsMitmHandler
INFO  - 收到 HTTPS CONNECT 请求：example.com:443
INFO  - 已连接到远程 HTTPS 服务器
INFO  - 🔑 开始处理 HTTPS CONNECT: example.com
INFO  - 🔐 准备 SSL 引擎：example.com
INFO  - ✅ SSL Handler 已添加：example.com
INFO  - ✅ 标记 HTTPS 隧道已建立：example.com
DEBUG  - ✅ 200 OK 已发送：example.com
DEBUG  - 🔀 隧道请求转发处理：GET /path
DEBUG  - ✈️ 转发请求到远程服务器：GET /path
```

### 错误日志示例

```
ERROR - 转发请求到远程服务器失败
WARN  - 收到非 CONNECT 方法的 HTTPS 请求：GET
ERROR - 设置客户端 SSL 失败：example.com
```

## 🛠️ 故障排除

### 问题 1: 代理无法连接
```bash
# 检查代理是否正在运行
ps aux | grep SmartProxy

# 检查端口是否监听
lsof -i :8888
lsof -i :8889

# 查看日志
tail -f logs/proxy.log
```

### 问题 2: 无法访问 HTTPS 网站
- ✅ 确保手机信任了 CA 证书
- ✅ 检查日志中是否有 SSL 错误
- ✅ 尝试访问 HTTP 网站先测试代理连接

### 问题 3: 特定网站无法访问
- 查看日志，检查是否有错误信息
- 可能是服务器拒绝了代理的证书
- 尝试重新启动代理

### 问题 4: 代理响应缓慢
- 检查网络连接质量（`ping 192.168.x.x`）
- 查看 CPU 和内存使用情况
- 增加 Maven 堆内存：`export MAVEN_OPTS="-Xmx2g"`

## 📝 配置文件

### application.yml
```yaml
# 代理配置
proxy:
  port: 8888          # HTTP/HTTPS 代理端口
  ws-port: 8889       # WebSocket 服务端口
  
# CA 证书配置
cert:
  ca-cert: src/main/resources/certs/ca.crt
  ca-key: src/main/resources/certs/ca.key
  key-password: pastekit
```

### logback.xml
```xml
<!-- 日志级别配置 -->
<root level="INFO">  <!-- DEBUG, INFO, WARN, ERROR -->
  <appender-ref ref="FILE" />
  <appender-ref ref="CONSOLE" />
</root>
```

## 🔐 安全注意事项

⚠️ **重要警告**：

1. **仅用于授权测试** - 在自己的设备或有许可的情况下使用
2. **隐私考虑** - 不要用于窃听他人的网络流量
3. **证书信任** - 仅在受信任的网络中使用自签名证书
4. **网络安全** - 代理可以看到所有 HTTPS 流量（明文）

## 🚀 高级用法

### 自定义拦截器

在 `SmartProxyWithWsServer.java` 中添加：

```java
// 添加自定义拦截器
CustomInterceptor customInterceptor = new CustomInterceptor();
interceptorChain.addInterceptor(customInterceptor);
```

### 扩展现有拦截器

实现 `ProxyInterceptor` 接口：

```java
public class MyInterceptor implements ProxyInterceptor {
    @Override
    public CompletableFuture<Void> onRequest(FullHttpRequest request) {
        // 处理请求
        return CompletableFuture.completedFuture(null);
    }
    
    @Override
    public CompletableFuture<Void> onResponse(FullHttpResponse response) {
        // 处理响应
        return CompletableFuture.completedFuture(null);
    }
}
```

### WebSocket 实时流量

连接到 WebSocket 获取实时流量事件：

```javascript
const ws = new WebSocket('ws://192.168.1.100:8889/ws');
ws.onmessage = (event) => {
    const trafficEvent = JSON.parse(event.data);
    console.log(trafficEvent);
};
```

## 📚 项目结构

```
pastekit-proxy/
├── src/main/java/com/pastekit/proxy/
│   ├── ProxyApplication.java           # Spring Boot 主类
│   ├── SmartProxyWithWsServer.java      # 代理服务器主类
│   ├── handler/
│   │   ├── ProxyInitializer.java        # 通道初始化
│   │   ├── ProxyRouterHandler.java      # 请求路由
│   │   ├── HttpProxyHandler.java        # HTTP 处理器
│   │   └── HttpsMitmHandler.java        # HTTPS MITM 处理器
│   ├── cert/
│   │   └── DynamicCertManager.java      # 证书动态生成
│   ├── interceptor/
│   │   ├── InterceptorChain.java        # 拦截器链
│   │   └── TrafficBroadcastInterceptor.java  # 流量广播
│   ├── broadcaster/
│   │   └── TrafficEventBroadcaster.java # WebSocket 广播器
│   └── ws/
│       ├── WsServerInitializer.java     # WebSocket 初始化
│       └── WsFrameHandler.java          # WebSocket 处理器
├── src/main/resources/
│   ├── application.yml                  # 配置文件
│   ├── logback.xml                      # 日志配置
│   └── certs/                           # CA 证书目录
├── logs/
│   └── proxy.log                        # 代理日志
├── FIX_SUMMARY.md                       # 修复说明
├── WIFI_TROUBLESHOOTING.md              # WiFi 故障排除
└── pom.xml                              # Maven 配置
```

## 🔄 最近更新

### 2026-03-08 修复内容

✅ **关键修复：解决手机无法展示页面问题**

- Pipeline 管理优化：动态添加处理器，避免冲突
- 隧道状态标记：通过 Channel 属性识别已建立的隧道
- 处理器自动路由：ProxyRouterHandler 动态选择合适的处理器
- 代码简化：消除复杂的 static 上下文访问

详见 `FIX_SUMMARY.md`

## 📞 技术支持

如有问题：

1. 检查 `logs/proxy.log` 中的错误日志
2. 参考 `WIFI_TROUBLESHOOTING.md` 故障排除指南
3. 查看 `FIX_SUMMARY.md` 了解最新修复
4. 验证网络配置：IP 地址、端口、防火墙

## 📄 许可证

本项目仅供学习和授权测试使用。

---

**更新时间**: 2026-03-08
**版本**: 1.0
**状态**: ✅ 生产就绪

