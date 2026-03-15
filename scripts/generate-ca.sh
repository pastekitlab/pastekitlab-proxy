#!/bin/bash

# CA 证书生成脚本
# 用于生成自签名 CA 证书和私钥，供 MITM 代理使用

OUTPUT_DIR="$HOME/.pastekit"
CA_NAME="pastekit-ca"
PASSWORD="changeit"
DAYS_VALID=3650

echo "======================================"
echo "PasteKit CA 证书生成工具"
echo "======================================"

# 创建输出目录
mkdir -p "$OUTPUT_DIR"

echo "1. 生成 CA 私钥（RSA 4096 位）..."
openssl genrsa -out "$OUTPUT_DIR/$CA_NAME.key" 4096

echo "2. 生成 CA 根证书..."
openssl req -new -x509 -days $DAYS_VALID \
    -key "$OUTPUT_DIR/$CA_NAME.key" \
    -out "$OUTPUT_DIR/$CA_NAME.crt" \
    -subj "/C=CN/ST=Beijing/L=Beijing/O=PasteKit/OU=Security/CN=PasteKit Root CA"

echo "3. 转换私钥格式为 PKCS12..."
openssl pkcs12 -export \
    -in "$OUTPUT_DIR/$CA_NAME.crt" \
    -inkey "$OUTPUT_DIR/$CA_NAME.key" \
    -out "$OUTPUT_DIR/$CA_NAME.p12" \
    -name "pastekit-ca" \
    -password pass:$PASSWORD

echo ""
echo "======================================"
echo "证书生成成功！"
echo "======================================"
echo "CA 证书：$OUTPUT_DIR/$CA_NAME.crt"
echo "CA 私钥 (PKCS12): $OUTPUT_DIR/$CA_NAME.p12"
echo "密码：$PASSWORD"
echo ""
echo "重要提示："
echo "1. 请将 CA 证书导入到浏览器和操作系统的受信任根证书颁发机构"
echo "2. 妥善保管私钥文件，不要泄露"
echo "3. 在启动代理服务器时配置正确的路径和密码"
echo "======================================"
