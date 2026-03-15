# 手机 WiFi 网络错误 - 故障排除指南

## 问题诊断

如果手机连接代理后出现 WiFi 网络错误，通常由以下原因造成：

### 1. **代理服务器未启动**
- 代理需要在电脑上运行 SmartProxyWithWsServer
- 确保端口 8888（HTTP/HTTPS 代理）和 8889（WebSocket）可用

### 2. **网络连接问题**
- 手机和电脑需要在同一 WiFi 网络上
- 防火墙可能阻止了连接

### 3. **证书信任问题**
- 手机需要信任代理的 CA 证书
- 对于 HTTPS，证书错误会导致连接失败

## 快速修复步骤

### 步骤 1: 启动代理服务器

**方式 A: 使用 Maven**
```bash
cd /Users/66mu/IdeaProjects/pastekit-proxy
mvn clean package -DskipTests
mvn exec:java -Dexec.mainClass="com.pastekit.proxy.SmartProxyWithWsServer" -Dexec.classpathScope=compile
```

**方式 B: 使用启动脚本**
```bash
cd /Users/66mu/IdeaProjects/pastekit-proxy
./start.sh
```

### 步骤 2: 验证代理正在运行

```bash
# 检查进程
ps aux | grep SmartProxy

# 检查端口监听
lsof -i :8888
lsof -i :8889

# 查看日志
tail -f logs/proxy.log
```

### 步骤 3: 配置手机 WiFi 代理

**iPhone:**
1. 设置 → WiFi
2. 连接的网络 → 详细
3. 代理 → 选择 "配置代理"
4. 手动输入：
   - 服务器：电脑 IP 地址（如 192.168.1.100）
   - 端口：8888

**Android:**
1. 设置 → WiFi
2. 长按已连接的网络 → 修改网络
3. 高级选项 → 代理 → 手动
4. 代理服务器：电脑 IP 地址
5. 代理端口：8888

### 步骤 4: 信任 CA 证书

对于 HTTPS 流量，手机需要信任代理的自签名 CA 证书：

**iPhone:**
1. 下载证书：访问代理的 CA 证书网址
2. 设置 → 通用 → VPN 与设备管理
3. 信任证书

**Android:**
1. 获取证书文件（位置：src/main/resources/certs/）
2. 设置 → 安全 → 加密与凭据
3. 安装证书

## 常见问题排查

### 问题 1: 无法连接到代理（连接被拒绝）

**原因：** 代理服务器未启动或端口不正确

**解决方案：**
```bash
# 确保代理正在运行
ps aux | grep java

# 检查端口 8888 是否监听
netstat -an | grep 8888

# 启动代理
cd /Users/66mu/IdeaProjects/pastekit-proxy
mvn exec:java -Dexec.mainClass="com.pastekit.proxy.SmartProxyWithWsServer"
```

### 问题 2: 代理连接超时

**原因：** 网络不可达或防火墙阻止

**解决方案：**
```bash
# 获取电脑 IP 地址
ifconfig | grep "inet " | grep -v 127.0.0.1

# 从手机 ping 电脑（验证网络连接）
# 例如：ping 192.168.1.100

# 检查防火墙设置
sudo pfctl -s rules | grep 8888
```

### 问题 3: HTTPS 网站显示证书错误

**原因：** 手机未信任代理的 CA 证书

**解决方案：**
1. 在手机浏览器中访问 `http://proxy.local:8888/` 或 `http://192.168.x.x:8888/`
2. 下载并安装 CA 证书
3. 在设置中信任证书

### 问题 4: 部分网站无法访问

**原因：** 可能是 HTTPS 隧道建立失败或 URL 识别问题

**解决方案：**
- 查看日志：`tail -f logs/proxy.log`
- 检查是否有错误日志
- 重新启动代理

## 日志分析

关键日志消息：

```
✅ 标记 HTTPS 隧道已建立
✅ 请求转发器已添加
🔀 隧道请求转发处理：GET /path
✈️ 转发请求到远程服务器
```

**错误日志示例：**
```
❌ 发送 200 OK 失败
❌ 转发请求到远程服务器失败
ERROR 隧道处理器异常
```

## 网络配置验证清单

- [ ] 代理服务器正在运行（8888 和 8889 端口监听）
- [ ] 手机和电脑在同一 WiFi 网络
- [ ] 手机代理配置正确（IP 和端口）
- [ ] 防火墙允许 8888 和 8889 端口
- [ ] 手机信任了代理的 CA 证书（HTTPS）
- [ ] 检查日志看是否有错误信息

## 高级诊断

### 启用详细日志
修改 `src/main/resources/logback.xml`：
```xml
<root level="DEBUG">  <!-- 改为 DEBUG -->
  <appender-ref ref="FILE" />
  <appender-ref ref="CONSOLE" />
</root>
```

### 使用 tcpdump 抓包
```bash
sudo tcpdump -i en0 -n 'tcp port 8888' -w proxy.pcap
# 分析生成的 proxy.pcap 文件
```

### 检查特定端口的连接
```bash
# 显示所有连接到代理的设备
lsof -i :8888 -P -n

# 监控实时连接
watch 'lsof -i :8888'
```

## 重置代理配置

如果出现问题，可以重置并重新启动：

```bash
cd /Users/66mu/IdeaProjects/pastekit-proxy

# 清理旧的构建
mvn clean

# 重新编译和打包
mvn compile

# 启动代理
mvn exec:java -Dexec.mainClass="com.pastekit.proxy.SmartProxyWithWsServer" -Dexec.classpathScope=compile
```

## 获取电脑 IP 地址

```bash
# 获取本机 IP（用于手机代理配置）
ifconfig en0 | grep "inet " | awk '{print $2}'

# 或者
ipconfig getifaddr en0
```

例如输出：`192.168.1.100`

## 性能和优化

如果代理响应缓慢：

1. **检查网络**：`ping 192.168.x.x` 看是否有丢包
2. **查看日志**：看是否有频繁的异常
3. **增加超时**：修改代码中的 `CONNECT_TIMEOUT_MILLIS`
4. **减少日志**：改为 INFO 或 WARN 级别

---

如果以上步骤无法解决问题，请：
1. 收集完整的日志文件
2. 检查防火墙和路由设置
3. 尝试使用 HTTP 而非 HTTPS（排除证书问题）

