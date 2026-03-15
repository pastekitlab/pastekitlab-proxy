#!/bin/bash

echo "=========================================="
echo "CA 证书信任问题诊断工具"
echo "=========================================="
echo ""

PROJECT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
CA_CERT="$PROJECT_DIR/ca-cert.pem"

# 1. 检查证书文件
echo "📄 1. 检查 CA 证书文件:"
if [ -f "$CA_CERT" ]; then
    echo "   ✅ 证书文件存在: $CA_CERT"
    ls -la "$CA_CERT" | awk '{print "   大小:", $5, "字节", "修改时间:", $6, $7, $8}'
else
    echo "   ❌ 证书文件不存在: $CA_CERT"
fi
echo ""

# 2. 检查证书内容
echo "📋 2. CA 证书详细信息:"
if [ -f "$CA_CERT" ]; then
    openssl x509 -in "$CA_CERT" -text -noout 2>/dev/null | grep -E "Issuer:|Subject:|Not Before|Not After" | sed 's/^/   /'
else
    echo "   ❌ 无法读取证书"
fi
echo ""

# 3. 检查系统钥匙串
echo "🔑 3. 检查 macOS 钥匙串中的证书:"
SYSTEM_KEYCHAIN=$(security find-certificate -c "PasteKit Root CA" /Library/Keychains/System.keychain 2>/dev/null)
LOGIN_KEYCHAIN=$(security find-certificate -c "PasteKit Root CA" ~/Library/Keychains/login.keychain-db 2>/dev/null)

if [ -n "$SYSTEM_KEYCHAIN" ]; then
    echo "   ✅ 系统钥匙串中找到证书"
else
    echo "   ⚠️  系统钥匙串未找到证书"
fi

if [ -n "$LOGIN_KEYCHAIN" ]; then
    echo "   ✅ 登录钥匙串中找到证书"
else
    echo "   ⚠️  登录钥匙串未找到证书"
fi

if [ -z "$SYSTEM_KEYCHAIN" ] && [ -z "$LOGIN_KEYCHAIN" ]; then
    echo "   ❌ 未在钥匙串中找到证书！需要先安装并信任 CA 证书"
    echo "      双击打开：open $CA_CERT"
fi
echo ""

# 4. 检查代理进程
echo "🚀 4. 检查代理服务状态:"
PROXY_PROCESS=$(ps aux | grep SmartProxyWithWsServer | grep -v grep)
if [ -n "$PROXY_PROCESS" ]; then
    echo "   ✅ 代理服务正在运行"
    echo "$PROXY_PROCESS" | awk '{print "   PID:", $2, "启动时间:", $9}'
else
    echo "   ❌ 代理服务未运行"
    echo "      启动命令：cd $PROJECT_DIR && ./start-proxy.sh"
fi
echo ""

# 5. 检查代理端口
echo "🔌 5. 检查代理端口监听:"
HTTP_PORT=$(lsof -i :8888 2>/dev/null | grep LISTEN)
if [ -n "$HTTP_PORT" ]; then
    echo "   ✅ HTTP 代理端口 8888 已监听"
    echo "$HTTP_PORT" | awk '{print "   进程:", $1, "PID:", $2}'
else
    echo "   ❌ HTTP 代理端口 8888 未被占用"
fi

WS_PORT=$(lsof -i :8889 2>/dev/null | grep LISTEN)
if [ -n "$WS_PORT" ]; then
    echo "   ✅ WebSocket 端口 8889 已监听"
else
    echo "   ⚠️  WebSocket 端口 8889 未被占用 (如果使用此功能)"
fi
echo ""

# 6. 检查日志文件
echo "📝 6. 检查代理日志:"
LOG_FILE="$PROJECT_DIR/logs/proxy.log"
if [ -f "$LOG_FILE" ]; then
    echo "   日志文件：$LOG_FILE"
    LAST_ERROR=$(tail -100 "$LOG_FILE" | grep -i "error\|exception\|fail" | tail -1)
    if [ -n "$LAST_ERROR" ]; then
        echo "   ⚠️  发现最近错误:"
        echo "   $LAST_ERROR"
    else
        echo "   ✅ 最近没有明显错误"
    fi
    
    # 检查证书生成记录
    CERT_COUNT=$(grep -c "证书生成成功" "$LOG_FILE" 2>/dev/null || echo 0)
    echo "   📊 已生成证书数量：$CERT_COUNT"
else
    echo "   ⚠️  日志文件不存在 (代理可能还未运行或日志未创建)"
fi
echo ""

# 7. 浏览器缓存建议
echo "🌐 7. 浏览器缓存清除建议:"
echo "   Safari:"
echo "      - 快捷键：Command + Option + E"
echo "      - 菜单：开发 -> 清空缓存"
echo ""
echo "   Chrome:"
echo "      - 地址：chrome://settings/clearBrowserData"
echo "      - 选择：缓存的图片和文件"
echo ""
echo "   Firefox:"
echo "      - 快捷键：Command + Shift + Delete"
echo "      - 选择：缓存"
echo ""

# 8. SSL 状态清除
echo "🔒 8. SSL 状态清除 (Chrome):"
echo "   访问：chrome://net-internals/#ssl"
echo "   点击：Clear SSL state"
echo ""

# 9. 快速修复建议
echo "💡 9. 快速修复步骤:"
echo "   1. 完全退出所有浏览器 (Command + Q)"
echo "   2. 重启代理服务"
echo "   3. 清除浏览器缓存和 SSL 状态"
echo "   4. 使用无痕模式测试"
echo "   5. 重新打开浏览器访问 HTTPS 网站"
echo ""

# 10. 证书信任验证
echo "✅ 10. 验证证书信任状态:"
if [ -f "$CA_CERT" ]; then
    CERT_SUBJECT=$(openssl x509 -in "$CA_CERT" -subject -noout | cut -d'=' -f2-)
    echo "   证书主题：$CERT_SUBJECT"
    
    # 尝试验证证书
    VERIFY_RESULT=$(security verify-cert -c "$CA_CERT" 2>&1)
    if echo "$VERIFY_RESULT" | grep -q "CSSMERR_TP_NOT_TRUSTED"; then
        echo "   ❌ 证书未被系统信任"
        echo "      操作：双击证书 -> 信任 -> 始终信任"
    elif echo "$VERIFY_RESULT" | grep -q "SecTrustResultCode: kSecTrustResultProceed"; then
        echo "   ✅ 证书已被系统信任"
    else
        echo "   ⚠️  证书信任状态未知，请手动检查钥匙串"
    fi
fi
echo ""

echo "=========================================="
echo "诊断完成!"
echo "=========================================="
echo ""
echo "如果仍有问题，请查看完整文档：CA_TRUST_TROUBLESHOOTING.md"
echo ""
