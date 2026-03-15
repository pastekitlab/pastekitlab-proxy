# 🚀 PasteKit 代理 - 快速开始指南

## 一分钟启动

### Step 1: 启动代理
```bash
cd /Users/66mu/IdeaProjects/pastekit-proxy
./start-proxy.sh
```

### Step 2: 获取电脑 IP
```bash
ifconfig en0 | grep "inet " | awk '{print $2}'
# 输出例如: 192.168.1.100
```

### Step 3: 手机配置代理

**iPhone:**
- 设置 → WiFi → 网络 → 代理 → 手动
- 服务器：`192.168.1.100`
- 端口：`8888`

**Android:**
- 设置 → WiFi → 修改 → 代理 → 手动
- 服务器：`192.168.1.100`
- 端口：`8888`

### Step 4: 测试
在手机浏览器访问任何网站，应该能正常加载

## ⚙️ 端口说明

| 端口 | 用途 | 说明 |
|------|------|------|
| 8888 | HTTP/HTTPS 代理 | 手机代理配置指向这个 |
| 8889 | WebSocket 服务 | 实时流量广播接收 |

## 🔐 HTTPS 网站访问

如果访问 HTTPS 网站提示证书错误：

1. **iPhone**: 在浏览器访问 `http://192.168.1.100:8888`，下载并安装证书
2. **Android**: 同上，在设置中安装证书

## ❌ 常见问题快速解决

### 问题：无法连接到代理
```bash
# 检查代理是否运行
ps aux | grep SmartProxy

# 检查端口是否监听
lsof -i :8888

# 查看错误日志
tail -100 logs/proxy.log | grep ERROR
```

### 问题：HTTPS 网站无法访问
- ✅ 信任代理的 CA 证书（见上面步骤）
- ✅ 检查代理日志中是否有 SSL 错误

### 问题：连接超时
```bash
# 测试网络是否连通
ping 192.168.1.100  # 用你的电脑 IP

# 查看网络配置
ifconfig en0
```

## 📊 日志查看

```bash
# 实时查看日志
tail -f logs/proxy.log

# 查看错误日志
tail -f logs/proxy.log | grep -E "ERROR|WARN"

# 查看 HTTPS 隧道建立
tail -f logs/proxy.log | grep "隧道"
```

## 🎯 预期行为

### 正常工作的日志输出
```
✅ 标记 HTTPS 隧道已建立
✅ 请求转发器已添加
🔀 隧道请求转发处理：GET /path
✈️ 转发请求到远程服务器
```

### 出现问题的日志输出
```
❌ 收到非 CONNECT 方法的 HTTPS 请求：GET
❌ 转发请求到远程服务器失败
ERROR 隧道处理器异常
```

## 🆘 需要帮助？

1. **查看完整文档**: `README_CN.md`
2. **故障排除**: `WIFI_TROUBLESHOOTING.md`
3. **技术详节**: `FIX_SUMMARY.md`
4. **完成报告**: `COMPLETION_REPORT.md`

## 💡 实用命令

```bash
# 获取本机 IP（用于手机代理配置）
ifconfig en0 | grep "inet " | awk '{print $2}'

# 停止代理
pkill -f SmartProxy

# 清理并重新启动
cd /Users/66mu/IdeaProjects/pastekit-proxy
mvn clean
./start-proxy.sh

# 仅查看 HTTPS 相关日志
tail -f logs/proxy.log | grep -iE "https|ssl|tunnel|certificate"

# 测试 HTTP 代理
curl -v -x http://127.0.0.1:8888 http://www.baidu.com
```

## ✨ 修复亮点

✅ **动态处理器管理** - 避免处理器冲突
✅ **隧道状态标记** - 精确控制请求流向
✅ **完整的错误处理** - 详细的日志记录
✅ **自动证书生成** - 支持 HTTPS 拦截

---

**更新**: 2026-03-08 | **状态**: ✅ 完成 | **版本**: 1.0

