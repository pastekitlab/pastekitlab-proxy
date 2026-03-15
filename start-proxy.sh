#!/bin/bash

# PasteKit 代理服务器启动脚本
# 使用方式: ./start-proxy.sh

set -e

PROJECT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
LOG_DIR="$PROJECT_DIR/logs"
LOG_FILE="$LOG_DIR/proxy.log"

# 创建日志目录
mkdir -p "$LOG_DIR"

echo "=========================================="
echo "PasteKit HTTP/HTTPS 代理服务器启动"
echo "=========================================="
echo ""

# 获取本机 IP
echo "📍 获取本机 IP 地址..."
LOCAL_IP=$(ifconfig en0 2>/dev/null | grep "inet " | grep -v 127.0.0.1 | awk '{print $2}' || echo "127.0.0.1")
echo "✅ 本机 IP: $LOCAL_IP"
echo ""

# 检查代理是否已在运行
echo "🔍 检查代理是否已在运行..."
if pgrep -f "SmartProxyWithWsServer" > /dev/null; then
    echo "⚠️  代理已在运行，正在停止..."
    pkill -f "SmartProxyWithWsServer" || true
    sleep 2
fi
echo ""

# 编译项目
echo "🔨 编译项目..."
cd "$PROJECT_DIR"
if ! mvn clean package -q -DskipTests 2>/dev/null; then
    echo "❌ 编译失败！"
    exit 1
fi
echo "✅ 编译成功"
echo ""

# 启动代理服务器
echo "🚀 启动代理服务器..."
echo "HTTP/HTTPS 代理端口: 8888"
echo "WebSocket 服务端口: 8889"
echo ""
echo "📱 手机配置："
echo "   WiFi 代理服务器: $LOCAL_IP"
echo "   代理端口: 8888"
echo ""
echo "📋 日志文件: $LOG_FILE"
echo "💡 按 Ctrl+C 停止代理"
echo "=========================================="
echo ""

# 启动代理
mvn exec:java -Dexec.mainClass="com.pastekit.proxy.SmartProxyWithWsServer" \
    -Dexec.classpathScope=compile 2>&1 | tee -a "$LOG_FILE"

