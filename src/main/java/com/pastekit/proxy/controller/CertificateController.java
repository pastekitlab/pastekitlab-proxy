package com.pastekit.proxy.controller;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.util.StreamUtils;
import org.springframework.web.bind.annotation.GetMapping;

import java.io.File;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;

/**
 * 证书下载控制器
 * 提供 CA 证书下载接口
 */
@Controller
public class CertificateController {

    private static final Logger logger = LoggerFactory.getLogger(CertificateController.class);

    /**
     * CA 证书默认路径
     */
    private static final String DEFAULT_CA_CERT_PATH = System.getProperty("user.home") + "/.pastekit/pastekit-ca.crt";

    @Value("${server.port:8080}")
    private int serverPort;

    private final Environment environment;

    public CertificateController(Environment environment) {
        this.environment = environment;
    }

    /**
     * 首页 - 展示系统状态和证书下载
     */
    @GetMapping("/")
    public ResponseEntity<String> index(Model model) {
        try {
            // 读取 HTML 模板文件
            Resource resource = new ClassPathResource("templates/index.html");
            String htmlContent;
            try (InputStream inputStream = resource.getInputStream()) {
                htmlContent = new String(inputStream.readAllBytes(), StandardCharsets.UTF_8);
            }
            
            // 获取运行时间
            long uptimeMillis = java.lang.management.ManagementFactory.getRuntimeMXBean().getUptime();
            long uptimeSeconds = uptimeMillis / 1000;
            long uptimeMinutes = uptimeSeconds / 60;
            long uptimeHours = uptimeMinutes / 60;
            
            String uptimeStr;
            if (uptimeHours > 0) {
                uptimeStr = String.format("%d小时 %d分钟", uptimeHours, uptimeMinutes % 60);
            } else if (uptimeMinutes > 0) {
                uptimeStr = String.format("%d分钟 %d秒", uptimeMinutes % 60, uptimeSeconds % 60);
            } else {
                uptimeStr = String.format("%d秒", uptimeSeconds);
            }
            
            // 获取本机 IP 地址
            String localIp = getLocalIpAddress();
            
            // 代理端口信息（固定值）
            String httpProxyPort = "8888";
            String wsProxyPort = "8889";
            
            // 替换模板中的变量
            htmlContent = htmlContent.replace("${uptime}", uptimeStr)
                    .replace("${localIp}", localIp)
                    .replace("${serverPort}", String.valueOf(serverPort))
                    .replace("${httpProxyPort}", httpProxyPort)
                    .replace("${wsProxyPort}", wsProxyPort)
                    .replace("${status}", "运行中");
            
            return ResponseEntity.ok()
                    .contentType(MediaType.valueOf("text/html; charset=UTF-8"))
                    .header(HttpHeaders.CACHE_CONTROL, "no-cache")
                    .header(HttpHeaders.PRAGMA, "no-cache")
                    .header(HttpHeaders.EXPIRES, "0")
                    .body(htmlContent);
        } catch (Exception e) {
            logger.error("加载首页失败", e);
            return ResponseEntity.status(500).body("<h1>加载失败</h1>");
        }
    }
    
    /**
     * 获取本机 IP 地址
     */
    private String getLocalIpAddress() {
        try {
            InetAddress inetAddress = InetAddress.getLocalHost();
            if (inetAddress != null) {
                return inetAddress.getHostAddress();
            }
        } catch (UnknownHostException e) {
            logger.warn("无法获取本机 IP 地址", e);
        }
        return "127.0.0.1";
    }

    /**
     * 获取证书信息页面
     */
    @GetMapping("/certs")
    public ResponseEntity<String> certificateInfo() {
        StringBuilder html = new StringBuilder();
        html.append("<!DOCTYPE html>\n");
        html.append("<html>\n");
        html.append("<head>\n");
        html.append("  <meta charset=\"UTF-8\">\n");
        html.append("  <meta name=\"viewport\" content=\"width=device-width, initial-scale=1.0\">\n");
        html.append("  <title>PasteKit 证书配置</title>\n");
        html.append("  <style>\n");
        html.append("    body { font-family: Arial, sans-serif; margin: 20px; background: #f5f5f5; }\n");
        html.append("    .container { max-width: 900px; margin: 0 auto; background: white; padding: 20px; border-radius: 8px; box-shadow: 0 2px 10px rgba(0,0,0,0.1); }\n");
        html.append("    h1 { color: #333; border-bottom: 2px solid #007bff; padding-bottom: 10px; }\n");
        html.append("    h2 { color: #007bff; margin-top: 30px; }\n");
        html.append("    .info-box { background: #e7f3ff; border-left: 4px solid #007bff; padding: 15px; margin: 15px 0; border-radius: 4px; }\n");
        html.append("    .step { background: #f9f9f9; border: 1px solid #ddd; padding: 15px; margin: 10px 0; border-radius: 4px; }\n");
        html.append("    .step-number { display: inline-block; background: #007bff; color: white; width: 30px; height: 30px; line-height: 30px; text-align: center; border-radius: 50%; margin-right: 10px; font-weight: bold; }\n");
        html.append("    code { background: #f4f4f4; padding: 2px 6px; border-radius: 3px; font-family: monospace; }\n");
        html.append("    .button { display: inline-block; background: #007bff; color: white; padding: 10px 20px; text-decoration: none; border-radius: 4px; margin: 5px; }\n");
        html.append("    .button:hover { background: #0056b3; }\n");
        html.append("    table { width: 100%; border-collapse: collapse; margin: 15px 0; }\n");
        html.append("    th, td { text-align: left; padding: 12px; border-bottom: 1px solid #ddd; }\n");
        html.append("    th { background: #f4f4f4; font-weight: bold; }\n");
        html.append("    .success { color: #28a745; }\n");
        html.append("    .warning { color: #ff9800; }\n");
        html.append("  </style>\n");
        html.append("</head>\n");
        html.append("<body>\n");
        html.append("  <div class=\"container\">\n");
        html.append("    <h1>🔐 PasteKit HTTPS 代理 - 证书配置指南</h1>\n");

        String localIp = getLocalIpAddress();

        html.append("    <div class=\"info-box\">\n");
        html.append("      <strong>📍 您的电脑IP地址：</strong> <code>").append(localIp).append("</code><br>\n");
        html.append("      <strong>🔌 代理端口：</strong> <code>8888</code><br>\n");
        html.append("      <strong>📥 证书文件服务器：</strong> <code>http://").append(localIp).append(":9999</code>\n");
        html.append("    </div>\n");

        html.append("    <h2>✅ 第一步：获取根CA证书</h2>\n");
        html.append("    <div class=\"info-box\">\n");
        html.append("      <p>点击下方按钮下载PasteKit根CA证书</p>\n");
        html.append("      <a class=\"button\" href=\"/download/ca\">⬇️ 下载 CA 证书 (PEM格式)</a>\n");
        html.append("    </div>\n");

        html.append("    <h2>📱 第二步：配置手机WiFi代理</h2>\n");

        html.append("    <h3>iOS (iPhone/iPad)</h3>\n");
        html.append("    <div class=\"step\">\n");
        html.append("      <span class=\"step-number\">1</span> 设置 → WiFi → 点击 ⓘ<br>\n");
        html.append("      <span class=\"step-number\">2</span> 向下滚动，点击\"配置代理\" → \"手动\"<br>\n");
        html.append("      <span class=\"step-number\">3</span> 输入：<br>\n");
        html.append("      &nbsp;&nbsp;&nbsp;&nbsp;服务器：<code>").append(localIp).append("</code><br>\n");
        html.append("      &nbsp;&nbsp;&nbsp;&nbsp;端口：<code>8888</code><br>\n");
        html.append("      <span class=\"step-number\">4</span> 点击保存\n");
        html.append("    </div>\n");

        html.append("    <h3>Android</h3>\n");
        html.append("    <div class=\"step\">\n");
        html.append("      <span class=\"step-number\">1</span> 设置 → WiFi → 长按已连接的WiFi<br>\n");
        html.append("      <span class=\"step-number\">2</span> 点击\"修改\" → 展开\"高级选项\"<br>\n");
        html.append("      <span class=\"step-number\">3</span> 代理改为\"手动\"，输入：<br>\n");
        html.append("      &nbsp;&nbsp;&nbsp;&nbsp;主机：<code>").append(localIp).append("</code><br>\n");
        html.append("      &nbsp;&nbsp;&nbsp;&nbsp;端口：<code>8888</code><br>\n");
        html.append("      <span class=\"step-number\">4</span> 点击保存\n");
        html.append("    </div>\n");

        html.append("    <h2>🔑 第三步：在手机上安装根CA证书</h2>\n");

        html.append("    <h3>iOS</h3>\n");
        html.append("    <div class=\"step\">\n");
        html.append("      <span class=\"step-number\">1</span> 在手机上打开Safari<br>\n");
        html.append("      <span class=\"step-number\">2</span> 访问：<code>http://").append(localIp).append(":9999</code><br>\n");
        html.append("      <span class=\"step-number\">3</span> 点击 <code>pastekit-ca.crt</code> 下载<br>\n");
        html.append("      <span class=\"step-number\">4</span> 系统弹窗显示 → 点击\"允许\"<br>\n");
        html.append("      <span class=\"step-number\">5</span> 设置 → 通用 → VPN与设备管理<br>\n");
        html.append("      <span class=\"step-number\">6</span> 找到\"PasteKit Root CA\" → 打开\"信任\"开关 ✅\n");
        html.append("    </div>\n");

        html.append("    <h3>Android</h3>\n");
        html.append("    <div class=\"step\">\n");
        html.append("      <span class=\"step-number\">1</span> 浏览器访问：<code>http://").append(localIp).append(":9999</code><br>\n");
        html.append("      <span class=\"step-number\">2</span> 点击 <code>pastekit-ca.crt</code> 下载<br>\n");
        html.append("      <span class=\"step-number\">3</span> 设置 → 安全 → 加密和凭据 → 从存储空间安装证书<br>\n");
        html.append("      <span class=\"step-number\">4</span> 选择下载的证书文件<br>\n");
        html.append("      <em class=\"warning\">⚠️ 注：需要root权限才能安装到系统证书库</em>\n");
        html.append("    </div>\n");

        html.append("    <h2>✨ 第四步：启动证书HTTP服务器</h2>\n");
        html.append("    <div class=\"info-box\">\n");
        html.append("      <p>如果您希望手机可以从网络下载证书，请在Mac上运行以下命令：</p>\n");
        html.append("      <code>/Users/66mu/.pastekit/start-cert-server.sh</code><br><br>\n");
        html.append("      之后手机可以访问 <code>http://").append(localIp).append(":9999</code> 下载证书\n");
        html.append("    </div>\n");

        html.append("    <h2>🧪 测试连接</h2>\n");
        html.append("    <div class=\"step\">\n");
        html.append("      在手机浏览器中访问：<br><br>\n");
        html.append("      ✓ <code>http://www.baidu.com</code> (HTTP)<br>\n");
        html.append("      ✓ <code>https://www.baidu.com</code> (HTTPS)<br><br>\n");
        html.append("      <span class=\"success\">如果两者都能正常显示，说明配置成功！</span>\n");
        html.append("    </div>\n");

        html.append("    <h2>📋 证书信息</h2>\n");
        html.append("    <table>\n");
        html.append("      <tr>\n");
        html.append("        <th>项目</th>\n");
        html.append("        <th>详情</th>\n");
        html.append("      </tr>\n");
        html.append("      <tr>\n");
        html.append("        <td>证书名称</td>\n");
        html.append("        <td>PasteKit Root CA</td>\n");
        html.append("      </tr>\n");
        html.append("      <tr>\n");
        html.append("        <td>证书类型</td>\n");
        html.append("        <td>X.509 (v3)</td>\n");
        html.append("      </tr>\n");
        html.append("      <tr>\n");
        html.append("        <td>签名算法</td>\n");
        html.append("        <td>SHA256 with RSA</td>\n");
        html.append("      </tr>\n");
        html.append("      <tr>\n");
        html.append("        <td>密钥长度</td>\n");
        html.append("        <td>2048位 RSA</td>\n");
        html.append("      </tr>\n");
        html.append("      <tr>\n");
        html.append("        <td>有效期</td>\n");
        html.append("        <td>10年 (2026-2036)</td>\n");
        html.append("      </tr>\n");
        html.append("    </table>\n");

        html.append("    <h2>❓ 常见问题</h2>\n");
        html.append("    <div class=\"step\">\n");
        html.append("      <strong>Q: 证书安装后仍显示\"不安全\"？</strong><br>\n");
        html.append("      A: iOS需要在\"VPN与设备管理\"中明确启用信任。Android需要root权限安装到系统证书库。<br><br>\n");
        html.append("      <strong>Q: 无法连接到代理？</strong><br>\n");
        html.append("      A: 检查手机和电脑是否在同一WiFi，以及IP地址和端口是否正确。<br><br>\n");
        html.append("      <strong>Q: HTTPS请求超时？</strong><br>\n");
        html.append("      A: 确保根CA证书已正确信任，以及域名证书生成正确（包含SAN扩展）。\n");
        html.append("    </div>\n");

        html.append("  </div>\n");
        html.append("</body>\n");
        html.append("</html>\n");

        return ResponseEntity.ok()
                .contentType(MediaType.valueOf("text/html; charset=UTF-8"))
                .header(HttpHeaders.CACHE_CONTROL, "no-cache")
                .body(html.toString());
    }

    /**
     * 下载 CA 证书
     * @return ResponseEntity 包含证书文件
     */
    @GetMapping("/download/ca")
    public ResponseEntity<Resource> downloadCaCertificate() {
        File caCertFile = new File(DEFAULT_CA_CERT_PATH);

        // 如果默认路径不存在，尝试当前目录
        if (!caCertFile.exists()) {
            caCertFile = new File("ca.crt");
        }

        if (!caCertFile.exists()) {
            logger.error("CA 证书文件不存在");
            return ResponseEntity.notFound().build();
        }

        Resource resource = new FileSystemResource(caCertFile);

        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + caCertFile.getName() + "\"")
                .contentType(MediaType.parseMediaType("application/x-x509-ca-cert"))
                .contentLength(caCertFile.length())
                .body(resource);
    }

    /**
     * 下载 CA 证书（PKCS12 格式，包含私钥）
     * 注意：这个文件包含私钥，应该谨慎分发
     */
    @GetMapping("/download/ca-pkcs12")
    public ResponseEntity<Resource> downloadCaPkcs12() {
        File caKeyFile = new File(DEFAULT_CA_CERT_PATH.replace(".crt", ".p12"));

        // 如果默认路径不存在，尝试当前目录
        if (!caKeyFile.exists()) {
            caKeyFile = new File("ca.p12");
        }

        if (!caKeyFile.exists()) {
            logger.error("CA PKCS12 文件不存在");
            return ResponseEntity.notFound().build();
        }

        Resource resource = new FileSystemResource(caKeyFile);

        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + caKeyFile.getName() + "\"")
                .contentType(MediaType.parseMediaType("application/x-pkcs12"))
                .contentLength(caKeyFile.length())
                .body(resource);
    }

    /**
     * 获取域名证书信息JSON API
     * 用于查看代理生成的域名证书详情
     */
    @GetMapping("/api/cert-info")
    public ResponseEntity<String> getCertificateInfo(String domain) {
        if (domain == null || domain.trim().isEmpty()) {
            return ResponseEntity.ok("{\"error\": \"请指定domain参数，例如: /api/cert-info?domain=www.baidu.com\"}");
        }

        domain = domain.trim();

        StringBuilder json = new StringBuilder();
        json.append("{\n");
        json.append("  \"domain\": \"").append(domain).append("\",\n");
        json.append("  \"status\": \"需要访问此域名以生成证书\",\n");
        json.append("  \"instructions\": {\n");
        json.append("    \"step1\": \"在浏览器访问：https://").append(domain).append("\",\n");
        json.append("    \"step2\": \"代理会自动为此域名生成证书\",\n");
        json.append("    \"step3\": \"然后再次访问此API即可查看证书信息\"\n");
        json.append("  },\n");
        json.append("  \"verification\": \"运行: /Users/66mu/.pastekit/verify-cert.sh ").append(domain).append("\"\n");
        json.append("}\n");

        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_JSON)
                .body(json.toString());
    }

    /**
     * 显示证书信息的HTML页面
     */
    @GetMapping("/cert-viewer")
    public ResponseEntity<String> certViewer(String domain) {
        if (domain == null || domain.trim().isEmpty()) {
            domain = "www.baidu.com";
        }

        StringBuilder html = new StringBuilder();
        html.append("<!DOCTYPE html>\n");
        html.append("<html>\n");
        html.append("<head>\n");
        html.append("  <meta charset=\"UTF-8\">\n");
        html.append("  <meta name=\"viewport\" content=\"width=device-width, initial-scale=1.0\">\n");
        html.append("  <title>证书查看器 - PasteKit</title>\n");
        html.append("  <style>\n");
        html.append("    * { margin: 0; padding: 0; box-sizing: border-box; }\n");
        html.append("    body { font-family: 'Segoe UI', Tahoma, Geneva, Verdana, sans-serif; background: #f0f2f5; padding: 20px; }\n");
        html.append("    .container { max-width: 1000px; margin: 0 auto; }\n");
        html.append("    .header { background: linear-gradient(135deg, #667eea 0%, #764ba2 100%); color: white; padding: 30px; border-radius: 8px; margin-bottom: 20px; box-shadow: 0 4px 15px rgba(0,0,0,0.2); }\n");
        html.append("    .header h1 { font-size: 28px; margin-bottom: 10px; }\n");
        html.append("    .header p { font-size: 16px; opacity: 0.9; }\n");
        html.append("    .card { background: white; border-radius: 8px; padding: 20px; margin-bottom: 20px; box-shadow: 0 2px 8px rgba(0,0,0,0.1); }\n");
        html.append("    .input-group { display: flex; gap: 10px; margin-bottom: 20px; }\n");
        html.append("    input { flex: 1; padding: 12px; border: 1px solid #ddd; border-radius: 4px; font-size: 16px; }\n");
        html.append("    button { padding: 12px 24px; background: #667eea; color: white; border: none; border-radius: 4px; cursor: pointer; font-size: 16px; font-weight: bold; }\n");
        html.append("    button:hover { background: #5568d3; }\n");
        html.append("    .info-section { margin-bottom: 20px; }\n");
        html.append("    .info-section h3 { color: #667eea; border-bottom: 2px solid #667eea; padding-bottom: 10px; margin-bottom: 15px; }\n");
        html.append("    .info-row { display: flex; padding: 10px 0; border-bottom: 1px solid #eee; }\n");
        html.append("    .info-label { flex: 0 0 200px; font-weight: bold; color: #666; }\n");
        html.append("    .info-value { flex: 1; color: #333; word-break: break-all; }\n");
        html.append("    .status { padding: 15px; border-radius: 4px; margin-bottom: 20px; }\n");
        html.append("    .status.info { background: #e3f2fd; color: #1565c0; border-left: 4px solid #1976d2; }\n");
        html.append("    .status.success { background: #e8f5e9; color: #2e7d32; border-left: 4px solid #4caf50; }\n");
        html.append("    .status.error { background: #ffebee; color: #c62828; border-left: 4px solid #f44336; }\n");
        html.append("    .loading { text-align: center; padding: 40px; color: #666; }\n");
        html.append("    .spinner { border: 4px solid #f3f3f3; border-top: 4px solid #667eea; border-radius: 50%; width: 40px; height: 40px; animation: spin 1s linear infinite; margin: 0 auto 20px; }\n");
        html.append("    @keyframes spin { 0% { transform: rotate(0deg); } 100% { transform: rotate(360deg); } }\n");
        html.append("    .code { background: #f5f5f5; padding: 10px; border-radius: 4px; font-family: monospace; font-size: 12px; overflow-x: auto; }\n");
        html.append("  </style>\n");
        html.append("</head>\n");
        html.append("<body>\n");
        html.append("  <div class=\"container\">\n");
        html.append("    <div class=\"header\">\n");
        html.append("      <h1>🔍 PasteKit 证书查看器</h1>\n");
        html.append("      <p>查看代理生成的域名证书详细信息</p>\n");
        html.append("    </div>\n");
        html.append("\n");
        html.append("    <div class=\"card\">\n");
        html.append("      <div class=\"input-group\">\n");
        html.append("        <input type=\"text\" id=\"domainInput\" value=\"").append(domain).append("\" placeholder=\"输入域名，例如: www.baidu.com\">\n");
        html.append("        <button onclick=\"loadCertInfo()\">查看证书</button>\n");
        html.append("      </div>\n");
        html.append("    </div>\n");
        html.append("\n");
        html.append("    <div id=\"result\"></div>\n");
        html.append("  </div>\n");
        html.append("\n");
        html.append("  <script>\n");
        html.append("    function loadCertInfo() {\n");
        html.append("      const domain = document.getElementById('domainInput').value.trim();\n");
        html.append("      if (!domain) {\n");
        html.append("        showError('请输入域名');\n");
        html.append("        return;\n");
        html.append("      }\n");
        html.append("      \n");
        html.append("      showLoading();\n");
        html.append("      \n");
        html.append("      fetch('/api/cert-info?domain=' + encodeURIComponent(domain))\n");
        html.append("        .then(r => r.json())\n");
        html.append("        .then(data => displayCertInfo(data, domain))\n");
        html.append("        .catch(err => showError('获取信息失败: ' + err.message));\n");
        html.append("    }\n");
        html.append("    \n");
        html.append("    function showLoading() {\n");
        html.append("      document.getElementById('result').innerHTML = '<div class=\"loading\"><div class=\"spinner\"></div><p>正在获取证书信息...</p></div>';\n");
        html.append("    }\n");
        html.append("    \n");
        html.append("    function showError(msg) {\n");
        html.append("      document.getElementById('result').innerHTML = '<div class=\"card\"><div class=\"status error\">❌ ' + msg + '</div></div>';\n");
        html.append("    }\n");
        html.append("    \n");
        html.append("    function displayCertInfo(data, domain) {\n");
        html.append("      if (data.error) {\n");
        html.append("        document.getElementById('result').innerHTML = `\n");
        html.append("          <div class=\"card\">\n");
        html.append("            <div class=\"status info\">ℹ️ ${data.error}</div>\n");
        html.append("            <p><strong>下一步:</strong></p>\n");
        html.append("            <ol style=\"margin-left: 20px;\">\n");
        html.append("              <li>在浏览器访问 https://${data.domain}</li>\n");
        html.append("              <li>代理会为此域名生成证书</li>\n");
        html.append("              <li>然后再次查看此页面</li>\n");
        html.append("            </ol>\n");
        html.append("            <p style=\"margin-top: 15px;\"><strong>验证证书:</strong></p>\n");
        html.append("            <div class=\"code\">").append("/Users/66mu/.pastekit/verify-cert.sh ").append(domain).append("</div>\n");
        html.append("          </div>\n");
        html.append("        `;\n");
        html.append("      }\n");
        html.append("    }\n");
        html.append("    \n");
        html.append("    // 页面加载时自动查询\n");
        html.append("    window.onload = function() {\n");
        html.append("      loadCertInfo();\n");
        html.append("    };\n");
        html.append("  </script>\n");
        html.append("</body>\n");
        html.append("</html>\n");

        return ResponseEntity.ok()
                .contentType(MediaType.valueOf("text/html; charset=UTF-8"))
                .body(html.toString());
    }
}
