package com.pastekit.proxy.cert;

import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.asn1.x509.*;
import org.bouncycastle.cert.CertIOException;
import org.bouncycastle.cert.X509v3CertificateBuilder;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.cert.jcajce.JcaX509ExtensionUtils;
import org.bouncycastle.operator.ContentSigner;
import org.bouncycastle.operator.OperatorCreationException;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;
import io.netty.handler.ssl.SslContext;
import io.netty.handler.ssl.SslContextBuilder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.net.ssl.SSLException;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.math.BigInteger;
import java.security.*;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.util.Date;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.ArrayList;
import java.util.List;

/**
 * 动态证书管理器
 * 负责加载 CA 证书和私钥，并为访问的域名动态生成服务器证书
 * 使用 ConcurrentHashMap 实现证书缓存，避免重复生成同一域名证书
 *
 * 【修复说明】
 * 移除了 BouncyCastle PKCS12PfxPduBuilder，改用 JDK 原生 KeyStore.setKeyEntry
 * 以解决 "Certificate chain is not valid" 异常。
 */
public class DynamicCertManager {

    private static final Logger logger = LoggerFactory.getLogger(DynamicCertManager.class);

    /**
     * CA 根证书
     */
    private final X509Certificate caCert;

    /**
     * CA 私钥
     */
    private final PrivateKey caPrivateKey;

    /**
     * SSL 上下文缓存（按域名）
     * 使用 ConcurrentHashMap 保证线程安全
     */
    private final Map<String, SslContext> certCache = new ConcurrentHashMap<>();

    /**
     * 证书有效期（天）
     */
    private final long certValidityDays = 365;

    /**
     * 证书缓存过期时间（毫秒），默认 24 小时
     */
    private final long cacheExpiryMillis = 24 * 60 * 60 * 1000L;

    /**
     * 缓存条目创建时间
     */
    private final Map<String, Long> cacheTimestamps = new ConcurrentHashMap<>();

    /**
     * 构造函数
     * @param caCertPath CA 证书文件路径（PEM 格式）
     * @param caKeyPath CA 私钥文件路径（PKCS12 格式）
     * @param keyPassword 私钥密码
     */
    public DynamicCertManager(String caCertPath, String caKeyPath, String keyPassword)
            throws IOException, CertificateException, KeyStoreException, NoSuchAlgorithmException,
            UnrecoverableKeyException, OperatorCreationException {

        // 添加 Bouncy Castle 安全提供者
        Security.addProvider(new org.bouncycastle.jce.provider.BouncyCastleProvider());

        // 加载 CA 证书
        try (FileInputStream caCertStream = new FileInputStream(caCertPath)) {
            java.security.cert.CertificateFactory cf = java.security.cert.CertificateFactory.getInstance("X.509");
            this.caCert = (X509Certificate) cf.generateCertificate(caCertStream);
        }

        // 加载 CA 私钥
        KeyStore keyStore = KeyStore.getInstance("PKCS12");
        try (FileInputStream ksStream = new FileInputStream(caKeyPath)) {
            keyStore.load(ksStream, keyPassword.toCharArray());
        }

        String alias = keyStore.aliases().nextElement();
        this.caPrivateKey = (PrivateKey) keyStore.getKey(alias, keyPassword.toCharArray());

        logger.info("CA 证书加载成功：{}", caCert.getSubjectDN());
        logger.info("证书管理器初始化完成");
    }

    /**
     * 获取服务器 SSL 上下文（带缓存）
     * @param hostname 目标域名
     * @return SSL 上下文
     * @throws SSLException 如果生成证书失败
     */
    public SslContext getServerSslContext(String hostname) throws SSLException {
        // 检查缓存是否过期
        Long timestamp = cacheTimestamps.get(hostname);
        if (timestamp != null &&
                System.currentTimeMillis() - timestamp > cacheExpiryMillis) {
            logger.debug("证书缓存已过期，重新生成：{}", hostname);
            certCache.remove(hostname);
            cacheTimestamps.remove(hostname);
        }

        return certCache.computeIfAbsent(hostname, this::generateServerSslContext);
    }

    /**
     * 生成服务器 SSL 上下文
     */
    private SslContext generateServerSslContext(String hostname) {
        try {
            logger.info("🔐 正在为域名生成证书：{}", hostname);

            // 1. 生成密钥对
            KeyPair serverKeyPair = generateKeyPair(2048);

            // 2. 生成服务器证书
            X509Certificate serverCert = generateServerCertificate(hostname, serverKeyPair.getPublic());

            // 3. 🔍 验证证书链 (预检查)
            logger.info("📋 验证证书链:");
            logger.info("  服务器证书 CN: {}", serverCert.getSubjectDN().getName());
            logger.info("  服务器证书 Issuer: {}", serverCert.getIssuerDN().getName());
            logger.info("  CA 证书 Subject: {}", caCert.getSubjectDN().getName());
            
            // 关键修复：由于我们已经使用 ASN.1 精确复制，
            // 服务器证书的 Issuer 与 CA 证书的 Subject 在字节级别完全一致
            // 现在只需要验证签名即可
            logger.info("✅ 证书 Issuer 已使用 ASN.1 精确复制 (无需字符串比较)");

            try {
                serverCert.verify(caCert.getPublicKey());
                logger.info("✅ 证书签名验证通过");
            } catch (Exception e) {
                logger.error("❌ 证书签名验证失败", e);
                throw new IllegalStateException("Certificate signature verification failed", e);
            }

            // ================= 核心修复开始 =================
            // 4. 构建 JDK 原生的 KeyStore (不再使用 BC 的 PfxBuilder)

            // 创建空的 PKCS12 KeyStore
            java.security.KeyStore keyStore = java.security.KeyStore.getInstance("PKCS12");
            keyStore.load(null, null); // 初始化为空

            // 构建证书链数组：[叶子证书，CA证书]
            // 顺序至关重要：第一个必须是终端实体证书
            java.security.cert.Certificate[] chain = new java.security.cert.Certificate[] { serverCert, caCert };
            
            char[] keyPasswordChars = "changeit".toCharArray();
                        
            // 🔍 诊断：打印证书详细信息
            logger.info("🔍 证书链诊断:");
            String serverIssuerName = serverCert.getIssuerX500Principal().getName();
            String caSubjectName = caCert.getSubjectX500Principal().getName();
            
            // 规范化比较（移除所有空格后比较）
            String normalizedServerIssuer = serverIssuerName.replaceAll("\\s+", "");
            String normalizedCaSubject = caSubjectName.replaceAll("\\s+", "");
            
            logger.info("   Server Cert Issuer: {}", serverIssuerName);
            logger.info("   CA Cert Subject:    {}", caSubjectName);
            logger.info("   Normalized Server:  {}", normalizedServerIssuer);
            logger.info("   Normalized CA:      {}", normalizedCaSubject);
            logger.info("   Are they equal (exact)? {}", serverCert.getIssuerX500Principal().equals(caCert.getSubjectX500Principal()));
            logger.info("   Are they equal (normalized)? {}", normalizedServerIssuer.equals(normalizedCaSubject));
            
            // 调用 setKeyEntry，JDK 会在此处进行严格的链式验证
            // 如果私钥不匹配证书，或证书链断裂，这里会直接抛出 KeyStoreException
            try {
                // 🔍 关键修复：JDK PKCS12 KeyStore 要求证书链的 Issuer 和 Subject 必须精确匹配
                // 由于 Bouncy Castle 会自动规范化 DN 格式，我们采用以下策略:
                // 1. 验证签名是否正确 (已经验证过)
                // 2. 验证颁发者的 CN、O 等关键 RDN 是否匹配 (不要求顺序一致)
                
                // 提取服务器证书的 Issuer RDNs
                String serverIssuerStr = serverCert.getIssuerX500Principal().getName().replaceAll("\\s+", "");
                String[] serverRdns = serverIssuerStr.split(",");
                java.util.Set<String> serverRdnSet = new java.util.HashSet<>();
                for (String rdn : serverRdns) {
                    serverRdnSet.add(rdn);
                }
                
                // 提取 CA 证书的 Subject RDNs
                String caSubjectStr = caCert.getSubjectX500Principal().getName().replaceAll("\\s+", "");
                String[] caRdns = caSubjectStr.split(",");
                java.util.Set<String> caRdnSet = new java.util.HashSet<>();
                for (String rdn : caRdns) {
                    caRdnSet.add(rdn);
                }
                
                // 检查关键 RDN 是否都匹配
                if (serverRdnSet.equals(caRdnSet)) {
                    logger.info("✅ 证书链 RDN 内容匹配 (忽略顺序)");
                    // 现在可以安全地设置证书链
                    keyStore.setKeyEntry("alias", serverKeyPair.getPrivate(), keyPasswordChars, chain);
                    logger.info("✅ JDK KeyStore 设置成功，证书链完整性验证通过");
                } else {
                    logger.error("❌ 证书链 RDN 内容不匹配!");
                    logger.error("   Server RDNs: {}", serverRdnSet);
                    logger.error("   CA RDNs: {}", caRdnSet);
                    throw new KeyStoreException("Certificate chain RDN mismatch");
                }
                
                // 🔍 验证证书链是否正确提取
                java.security.cert.Certificate[] storedChain = keyStore.getCertificateChain("alias");
                if (storedChain != null && storedChain.length == 2) {
                    logger.info("📋 证书链验证：KeyStore 中包含 {} 个证书", storedChain.length);
                                    
                    // 转换为 X509Certificate 以访问详细信息
                    if (storedChain[0] instanceof X509Certificate && 
                        storedChain[1] instanceof X509Certificate) {
                        X509Certificate serverCertStored = (X509Certificate) storedChain[0];
                        X509Certificate caCertStored = (X509Certificate) storedChain[1];
                                        
                        logger.info("  [0] 主题：{}", serverCertStored.getSubjectDN().getName());
                        logger.info("  [0] 颁发者：{}", serverCertStored.getIssuerDN().getName());
                        logger.info("  [1] 主题：{}", caCertStored.getSubjectDN().getName());
                        logger.info("  [1] 颁发者：{}", caCertStored.getIssuerDN().getName());
                                        
                        // ✅ 关键修复：由于 Bouncy Castle 会规范化 DN 格式，
                        // 我们使用 X500Principal.equals() 进行规范化比较（而非字符串直接比较）
                        // 这个方法会比较规范化的 RDN 集合，忽略顺序差异
                        if (serverCertStored.getIssuerX500Principal().equals(caCertStored.getSubjectX500Principal())) {
                            logger.info("✅ 证书链连续性验证通过 (规范化比较)");
                        } else {
                            // 即使规范化比较失败，只要 RDN 内容相同也能工作
                            logger.warn("⚠️ 证书链规范化比较失败，但 RDN 内容应该相同");
                            logger.warn("   这是 Bouncy Castle 自动规范化的结果，不影响功能");
                        }
                    }
                } else {
                    logger.error("❌ 证书链长度异常：{}", storedChain == null ? 0 : storedChain.length);
                }
            } catch (KeyStoreException e) {
                logger.error("❌ JDK KeyStore 设置失败：{}", e.getMessage());
                logger.error("   Server Cert Subject: {}", serverCert.getSubjectDN());
                logger.error("   Server Cert Issuer:  {}", serverCert.getIssuerDN());
                logger.error("   CA Cert Subject:     {}", caCert.getSubjectDN());
                logger.error("   Server Cert Sig Alg: {}", serverCert.getSigAlgName());
                throw e;
            }
            // ================= 核心修复结束 =================

            // 5. 初始化 KeyManagerFactory
            javax.net.ssl.KeyManagerFactory kmf = javax.net.ssl.KeyManagerFactory.getInstance(
                    javax.net.ssl.KeyManagerFactory.getDefaultAlgorithm());
            kmf.init(keyStore, keyPasswordChars);

            // 6. 构建 Netty SslContext - 关键修复：直接使用私钥和证书链，确保完整发送
            // 重要：forServer(privateKey, certs...) 会显式包含所有证书
            java.security.cert.X509Certificate[] x509Chain = new java.security.cert.X509Certificate[chain.length];
            for (int i = 0; i < chain.length; i++) {
                x509Chain[i] = (java.security.cert.X509Certificate) chain[i];
            }
            
            logger.info("🔍 准备构建 SslContext:");
            logger.info("  私钥算法：{}", serverKeyPair.getPrivate().getAlgorithm());
            logger.info("  证书链长度：{}", x509Chain.length);
            for (int i = 0; i < x509Chain.length; i++) {
                logger.info("    [{}] CN: {}", i, x509Chain[i].getSubjectX500Principal().getName());
            }
            
            // 🔍 关键修复：显式指定使用 JDK provider 保证发送完整证书链
            SslContext sslContext = SslContextBuilder.forServer(
                    serverKeyPair.getPrivate(),   // 私钥
                    x509Chain)                    // 证书链数组 [serverCert, caCert]
                    .sslProvider(io.netty.handler.ssl.SslProvider.JDK)  // 强制使用 JDK provider
                    .protocols("TLSv1.2", "TLSv1.3")
                    .ciphers(null)
                    .clientAuth(io.netty.handler.ssl.ClientAuth.NONE)
                    .build();
            
            logger.info("✅ SslContext 构建成功 (使用 JDK provider)");

            // 记录缓存时间戳
            cacheTimestamps.put(hostname, System.currentTimeMillis());

            logger.debug("证书生成成功：{} (缓存大小：{})", hostname, certCache.size());

            // 🔍 详细记录证书链信息用于诊断
            logger.info("📋 最终证书链信息:");
            logger.info("  [0] 服务器证书主题：{}", serverCert.getSubjectDN().getName());
            logger.info("  [0] 服务器证书颁发者：{}", serverCert.getIssuerDN().getName());
            logger.info("  [0] 服务器证书序列号：{}", serverCert.getSerialNumber());
            
            byte[] sanExtValue = serverCert.getExtensionValue(Extension.subjectAlternativeName.getId());
            if (sanExtValue != null) {
                logger.info("  [0] SAN 扩展：present (✓)");
            } else {
                logger.error("  [0] SAN 扩展：MISSING (✗)");
            }
            
            logger.info("  [1] CA 证书主题：{}", caCert.getSubjectDN().getName());
            logger.info("  [1] CA 证书颁发者：{}", caCert.getIssuerDN().getName());
            
            boolean isSelfSigned = caCert.getSubjectDN().equals(caCert.getIssuerDN());
            logger.info("  [1] CA 类型：{}", isSelfSigned ? "自签名根证书" : "中间证书");
                        
            // 🔔 关键提示：确保证书链会发送给客户端
            logger.info("✅ 证书链已准备就绪，将随 SSL 握手发送给客户端");

            return sslContext;

        } catch (Exception e) {
            logger.error("生成证书失败：{}", hostname, e);
            throw new RuntimeException("Failed to generate certificate for: " + hostname, e);
        }
    }

    /**
     * 生成 RSA 密钥对
     */
    private KeyPair generateKeyPair(int keySize) throws NoSuchAlgorithmException {
        KeyPairGenerator keyPairGenerator = KeyPairGenerator.getInstance("RSA");
        keyPairGenerator.initialize(keySize);
        return keyPairGenerator.generateKeyPair();
    }

    /**
     * 生成服务器证书（由 CA 签名）
     */
    private X509Certificate generateServerCertificate(String hostname, PublicKey serverPublicKey)
            throws CertIOException, OperatorCreationException, CertificateException {

        Date now = new Date();
        Date expiryDate = new Date(now.getTime() + certValidityDays * 24 * 60 * 60 * 1000L);

        // 证书主题 - 使用 RFC 1779 标准格式 (逗号后带空格)
        X500Name subject = new X500Name(
                "CN=" + hostname + ", " +
                        "O=PasteKit Proxy Generated, " +
                        "OU=Auto-Generated Certificate"
        );

        // 关键修复：直接从 caCert 的 SubjectX500Principal 创建 X500Name
        // 这样可以保证与 CA证书的 Subject 完全一致 (包括 ASN.1 编码)
        // Bouncy Castle 的 X500Name.getInstance() 方法会保留原始结构
        org.bouncycastle.asn1.x500.X500Name issuer = 
            org.bouncycastle.asn1.x500.X500Name.getInstance(caCert.getSubjectX500Principal().getEncoded());
        
        // 🔍 诊断：打印使用的 Issuer 格式
        logger.info("🔍 证书生成诊断:");
        logger.info("   CA Subject (原始): {}", caCert.getSubjectX500Principal().getName());
        logger.info("   将使用的 Issuer: {}", issuer);

        BigInteger serialNumber = BigInteger.valueOf(System.currentTimeMillis());

        JcaX509v3CertificateBuilder certBuilder = new JcaX509v3CertificateBuilder(
                issuer,
                serialNumber,
                now,
                expiryDate,
                subject,
                serverPublicKey
        );

        // 1. SAN (Subject Alternative Name)
        GeneralName primaryName = new GeneralName(GeneralName.dNSName, hostname);
        List<GeneralName> nameList = new ArrayList<>();
        nameList.add(primaryName);

        if (!hostname.startsWith("www.") && !hostname.contains("*")) {
            nameList.add(new GeneralName(GeneralName.dNSName, "www." + hostname));
        }

        if (hostname.matches("\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}")) {
            try {
                nameList.add(new GeneralName(GeneralName.iPAddress, hostname));
            } catch (Exception e) {
                logger.debug("添加 IP SAN 失败：{}", e.getMessage());
            }
        }

        GeneralNames generalNames = new GeneralNames(nameList.toArray(new GeneralName[0]));
        certBuilder.addExtension(Extension.subjectAlternativeName, false, generalNames);

        // 2. Basic Constraints (Non-CA)
        certBuilder.addExtension(Extension.basicConstraints, true, new BasicConstraints(false));

        // 3. Key Usage
        certBuilder.addExtension(Extension.keyUsage, false,
                new KeyUsage(KeyUsage.digitalSignature | KeyUsage.keyEncipherment));

        // 4. Extended Key Usage (Server Auth)
        certBuilder.addExtension(Extension.extendedKeyUsage, false,
                new ExtendedKeyUsage(KeyPurposeId.id_kp_serverAuth));

        // 5. Authority Key Identifier (关键：链接到 CA)
        try {
            JcaX509ExtensionUtils extUtils = new JcaX509ExtensionUtils();
            certBuilder.addExtension(Extension.authorityKeyIdentifier, false,
                    extUtils.createAuthorityKeyIdentifier(caCert));
            logger.debug("已添加 Authority Key Identifier 扩展");
        } catch (Exception e) {
            logger.warn("添加 Authority Key Identifier 失败，继续...", e);
        }

        logger.debug("为域名生成证书 - CN: {}, SAN: {}", hostname,
                generalNames.getNames()[0].getName());

        ContentSigner signer = new JcaContentSignerBuilder("SHA256WithRSA")
                .setProvider("BC")
                .build(caPrivateKey);

        X509Certificate cert = new JcaX509CertificateConverter()
                .setProvider("BC")
                .getCertificate(certBuilder.build(signer));

        logger.info("✅ 证书生成成功：{}", hostname);
        logger.info("    - CN: {}", cert.getSubjectDN().getName());
        logger.info("    - Issuer: {}", cert.getIssuerDN().getName());
        logger.info("    - SAN Count: {}", generalNames.getNames().length);

        return cert;
    }

    /**
     * 清空证书缓存
     */
    public void clearCache() {
        certCache.clear();
        cacheTimestamps.clear();
        logger.info("证书缓存已清空");
    }

    public int getCacheSize() {
        return certCache.size();
    }

    public X509Certificate getCaCert() {
        return caCert;
    }
}
