# macOS CA 证书信任问题排查指南

## 问题现象
- ✅ CA 证书已在 macOS 钥匙串中设置为"始终信任"
- ❌ 浏览器访问 HTTPS 网站仍显示"不安全链接"

## 可能原因及解决方案

### 1. 浏览器 SSL 状态缓存（最常见）

**Safari:**
```bash
# 清除 Safari 缓存
rm -rf ~/Library/Caches/com.apple.Safari/*

# 清除所有网站数据
# Safari -> 偏好设置 -> 隐私 -> 管理网站数据 -> 全部移除
```

**Chrome:**
```bash
# 方法 1: 清除浏览器数据
# Chrome -> 设置 -> 隐私和安全 -> 清除浏览数据
# 选择"时间范围": 时间不限
# 勾选"缓存的图片和文件"

# 方法 2: 清除 SSL 状态
# Chrome -> 设置 -> 隐私和安全 -> 安全 -> 管理设备端证书
# 或者访问：chrome://settings/security
```

**Firefox:**
```bash
# Firefox 有独立的证书存储
# Firefox -> 偏好设置 -> 隐私与安全 -> 查看证书
# 确保 PasteKit Root CA 在"证书颁发机构"标签页中
```

### 2. 检查 CA 证书是否正确安装

**验证步骤:**
```bash
# 1. 打开钥匙串访问 (Keychain Access)
# 2. 搜索 "PasteKit Root CA"
# 3. 双击证书
# 4. 展开"信任"下拉菜单
# 5. 确认"使用此证书时"设置为"始终信任"
# 6. 关闭后需要输入密码确认
```

**命令行验证:**
```bash
# 检查系统钥匙串中的证书
security find-certificate -c "PasteKit Root CA" /Library/Keychains/System.keychain

# 检查登录钥匙串中的证书
security find-certificate -c "PasteKit Root CA" ~/Library/Keychains/login.keychain-db
```

### 3. 重启浏览器和代理服务

```bash
# 1. 完全退出浏览器
# Safari: Command+Q
# Chrome: Command+Q
# Firefox: Command+Q

# 2. 重启代理
cd /Users/66mu/IdeaProjects/pastekit-proxy
./start-proxy.sh

# 3. 重新打开浏览器测试
```

### 4. 检查动态生成的证书

**查看代理日志:**
```bash
# 实时查看证书生成信息
tail -f logs/proxy.log | grep "证书生成成功"

# 查看证书详细信息
tail -f logs/proxy.log | grep -A 20 "📋 证书详细信息"
```

**关键检查点:**
- ✅ CN (Common Name) 必须与访问的域名一致
- ✅ SAN (Subject Alternative Name) 必须包含访问的域名
- ✅ Key Usage 必须包含 digitalSignature 和 keyEncipherment
- ✅ Extended Key Usage 必须包含 serverAuth
- ✅ Authority Key Identifier 必须存在
- ✅ Subject Key Identifier 必须存在

### 5. 浏览器特定设置

**Safari:**
```bash
# 启用开发菜单
# Safari -> 偏好设置 -> 高级 -> 勾选"在菜单栏中显示'开发'菜单"

# 然后：开发 -> 清空缓存
```

**Chrome:**
```bash
# 禁用 HSTS (如果目标网站有 HSTS)
# chrome://net-internals/#hsts
# 在 "Delete domain security policies" 中输入域名并删除

# 清除 SSL 会话缓存
# chrome://net-internals/#ssl
# 点击 "Clear SSL state"
```

### 6. 检查系统时间

```bash
# 确保证书有效期内的系统时间
date

# 如果时间不正确，开启自动设置
# 系统偏好设置 -> 日期与时间 -> 自动设置日期与时间
```

### 7. 强制刷新浏览器

**快捷键:**
- Safari: `Command + Option + E`
- Chrome: `Command + Shift + R`
- Firefox: `Command + Shift + R`

### 8. 使用无痕模式测试

```bash
# Safari: File -> New Private Window (Command + Shift + N)
# Chrome: File -> New Incognito Window (Command + Shift + N)
# Firefox: File -> New Private Window (Command + Shift + N)
```

### 9. 检查代理配置

**macOS 代理设置:**
```bash
# 系统偏好设置 -> 网络 -> Wi-Fi -> 高级 -> 代理
# 确认:
#   ✓ Web 代理 (HTTP): 127.0.0.1:8888
#   ✓ 安全 Web 代理 (HTTPS): 127.0.0.1:8888
```

**手机代理设置 (如果使用手机测试):**
```
WiFi -> 配置代理 -> 手动
服务器：电脑 IP 地址
端口：8888
```

### 10. 重新安装 CA 证书

```bash
# 1. 从钥匙串删除旧证书
# 钥匙串访问 -> 搜索 "PasteKit Root CA" -> 删除

# 2. 重新安装
open /Users/66mu/IdeaProjects/pastekit-proxy/ca-cert.pem

# 3. 在钥匙串中双击证书，设置为"始终信任"

# 4. 重启所有浏览器
```

## 快速诊断脚本

```bash
#!/bin/bash
echo "=== CA 证书检查 ==="
echo "1. 检查证书文件:"
ls -la /Users/66mu/IdeaProjects/pastekit-proxy/ca-cert.pem

echo -e "\n2. 检查证书内容:"
openssl x509 -in /Users/66mu/IdeaProjects/pastekit-proxy/ca-cert.pem -text -noout | head -20

echo -e "\n3. 检查系统钥匙串:"
security find-certificate -c "PasteKit Root CA" /Library/Keychains/System.keychain 2>/dev/null || echo "❌ 系统钥匙串未找到"
security find-certificate -c "PasteKit Root CA" ~/Library/Keychains/login.keychain-db 2>/dev/null || echo "❌ 登录钥匙串未找到"

echo -e "\n4. 检查代理进程:"
ps aux | grep SmartProxyWithWsServer | grep -v grep || echo "❌ 代理未运行"

echo -e "\n5. 检查代理端口:"
lsof -i :8888 || echo "❌ 端口 8888 未被占用"

echo -e "\n6. 清除浏览器缓存建议:"
echo "   Safari: Command+Option+E"
echo "   Chrome: chrome://settings/clearBrowserData"
echo "   Firefox: Command+Shift+Delete"
```

保存为 `check-ca-trust.sh`，然后运行:
```bash
chmod +x check-ca-trust.sh
./check-ca-trust.sh
```

## 终极解决方案

如果以上方法都无效，尝试这个完整流程:

```bash
# 1. 停止所有浏览器
killall Safari Google\ Chrome Firefox

# 2. 清除所有浏览器缓存
rm -rf ~/Library/Caches/com.apple.Safari/*
rm -rf ~/Library/Application\ Support/Google/Chrome/Default/Cache/*
rm -rf ~/Library/Application\ Support/Firefox/Profiles/*/cache2/*

# 3. 清除 SSL 状态
# (手动操作) Chrome: chrome://net-internals/#ssl -> Clear SSL state
# (手动操作) Safari: 开发 -> 清空缓存

# 4. 重启代理
cd /Users/66mu/IdeaProjects/pastekit-proxy
./start-proxy.sh &

# 5. 等待代理启动
sleep 5

# 6. 打开浏览器测试
open -a Safari https://www.example.com
```

## 联系支持

如果问题仍然存在，请提供以下信息:
1. macOS 版本: `sw_vers`
2. 浏览器版本
3. CA 证书详情: `openssl x509 -in ca-cert.pem -text -noout`
4. 代理日志: `tail -100 logs/proxy.log`
5. 钥匙串截图 (显示证书信任状态)
