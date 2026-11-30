package com.liroam.payment.adapter.lakala;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 拉卡拉开放平台 V3 纯 JDK 加签与 X.509 .cer 证书验签工具（LKLAPI-SHA256withRSA）。
 */
public final class LakalaCrypto {

    public static final String AUTH_SCHEME = "LKLAPI-SHA256withRSA";
    private static final String SIGN_ALGO = "SHA256withRSA";
    private static final String NONCE_CHARS = "0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ";
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final long MAX_NOTIFY_SKEW_SECONDS = 900L;

    private LakalaCrypto() {
    }

    public static String randomNonce(int len) {
        StringBuilder sb = new StringBuilder(len);
        for (int i = 0; i < len; i++) {
            sb.append(NONCE_CHARS.charAt(SECURE_RANDOM.nextInt(NONCE_CHARS.length())));
        }
        return sb.toString();
    }

    public static PrivateKey parsePrivateKey(String pem) {
        if (pem == null || pem.isBlank()) {
            throw new IllegalArgumentException("商户 RSA 私钥为空");
        }
        try {
            boolean pkcs1 = pem.contains("BEGIN RSA PRIVATE KEY");
            String cleaned = pem
                    .replaceAll("-----BEGIN [A-Z0-9 ]+-----", "")
                    .replaceAll("-----END [A-Z0-9 ]+-----", "")
                    .replaceAll("\\s+", "");
            byte[] der = Base64.getDecoder().decode(cleaned);
            if (pkcs1) {
                der = wrapPkcs1InPkcs8(der);
            }
            return KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(der));
        } catch (GeneralSecurityException | IllegalArgumentException | IOException e) {
            throw new IllegalArgumentException("商户 RSA 私钥解析失败: " + e.getMessage(), e);
        }
    }

    public static List<X509Certificate> parseCertificates(String certsPem) {
        if (certsPem == null || certsPem.isBlank()) {
            throw new IllegalArgumentException("网关验签公钥证书(.cer)为空");
        }
        try {
            CertificateFactory cf = CertificateFactory.getInstance("X.509");
            Collection<? extends Certificate> parsed = cf.generateCertificates(
                    new ByteArrayInputStream(certsPem.trim().getBytes(StandardCharsets.UTF_8)));
            List<X509Certificate> certs = new ArrayList<>();
            for (Certificate cert : parsed) {
                if (cert instanceof X509Certificate x509) {
                    certs.add(x509);
                }
            }
            if (certs.isEmpty()) {
                throw new IllegalArgumentException("未解析到有效的 X.509 证书");
            }
            return certs;
        } catch (GeneralSecurityException e) {
            throw new IllegalArgumentException("网关验签公钥证书(.cer)解析失败: " + e.getMessage(), e);
        }
    }

    public static String buildAuthorizationHeader(
            String appId,
            String serialNo,
            long timestampSec,
            String nonceStr,
            String rawJsonBody,
            PrivateKey privateKey) {
        String message = appId + "\n"
                + serialNo + "\n"
                + timestampSec + "\n"
                + nonceStr + "\n"
                + rawJsonBody + "\n";
        String signature = signBase64(privateKey, message.getBytes(StandardCharsets.UTF_8));
        return AUTH_SCHEME
                + " appid=\"" + appId + "\","
                + "serial_no=\"" + serialNo + "\","
                + "timestamp=\"" + timestampSec + "\","
                + "nonce_str=\"" + nonceStr + "\","
                + "signature=\"" + signature + "\"";
    }

    public static boolean verifySyncResponse(
            Map<String, List<String>> responseHeaders,
            byte[] rawBody,
            List<X509Certificate> trustedCerts) {
        String appId = firstHeader(responseHeaders, "Lklapi-Appid");
        String serial = firstHeader(responseHeaders, "Lklapi-Serial");
        String timestamp = firstHeader(responseHeaders, "Lklapi-Timestamp");
        String nonce = firstHeader(responseHeaders, "Lklapi-Nonce");
        String signatureB64 = firstHeader(responseHeaders, "Lklapi-Signature");

        if (isBlank(timestamp) || isBlank(nonce) || isBlank(signatureB64)) {
            return false;
        }
        byte[] sigBytes;
        try {
            sigBytes = Base64.getDecoder().decode(signatureB64.trim());
        } catch (IllegalArgumentException e) {
            return false;
        }

        List<X509Certificate> ordered = orderBySerial(trustedCerts, serial);
        if (!isBlank(appId) && !isBlank(serial)) {
            byte[] fiveLine = concatLinesAndBody(appId + "\n" + serial + "\n" + timestamp + "\n" + nonce + "\n", rawBody);
            if (verifyAgainstAny(ordered, fiveLine, sigBytes)) {
                return true;
            }
        }
        byte[] threeLine = concatLinesAndBody(timestamp + "\n" + nonce + "\n", rawBody);
        return verifyAgainstAny(ordered, threeLine, sigBytes);
    }

    public static NotifyVerifyOutcome verifyAsyncNotify(
            Map<String, String> headers,
            byte[] rawBody,
            List<X509Certificate> trustedCerts,
            Clock clock) {
        if (rawBody == null || rawBody.length == 0) {
            return new NotifyVerifyOutcome(false, "回调请求体为空");
        }
        String auth = headerIgnoreCase(headers, "Authorization");
        String appId = headerIgnoreCase(headers, "Lklapi-Appid");
        String serial = headerIgnoreCase(headers, "Lklapi-Serial");
        String timestamp = headerIgnoreCase(headers, "Lklapi-Timestamp");
        String nonce = headerIgnoreCase(headers, "Lklapi-Nonce");
        String signatureB64 = headerIgnoreCase(headers, "Lklapi-Signature");

        if (!isBlank(auth) && auth.trim().startsWith(AUTH_SCHEME)) {
            Map<String, String> attrs = parseAuthAttributes(auth.trim().substring(AUTH_SCHEME.length()).trim());
            if (isBlank(appId)) {
                appId = attrs.get("appid");
            }
            if (isBlank(serial)) {
                serial = attrs.getOrDefault("serial_no", attrs.get("serial"));
            }
            if (isBlank(timestamp)) {
                timestamp = attrs.get("timestamp");
            }
            if (isBlank(nonce)) {
                nonce = attrs.getOrDefault("nonce_str", attrs.get("nonce"));
            }
            if (isBlank(signatureB64)) {
                signatureB64 = attrs.get("signature");
            }
        }

        if (isBlank(timestamp) || isBlank(nonce) || isBlank(signatureB64)) {
            return new NotifyVerifyOutcome(false, "缺少回调签名头(timestamp/nonce_str/signature)");
        }

        try {
            long ts = Long.parseLong(timestamp.trim());
            long now = clock.instant().getEpochSecond();
            if (Math.abs(now - ts) > MAX_NOTIFY_SKEW_SECONDS) {
                return new NotifyVerifyOutcome(false, "回调时间戳超出防重放窗口");
            }
        } catch (NumberFormatException e) {
            return new NotifyVerifyOutcome(false, "回调时间戳格式非法");
        }

        byte[] sigBytes;
        try {
            sigBytes = Base64.getDecoder().decode(signatureB64.trim());
        } catch (IllegalArgumentException e) {
            return new NotifyVerifyOutcome(false, "回调签名 Base64 非法");
        }

        List<X509Certificate> ordered = orderBySerial(trustedCerts, serial);
        byte[] threeLine = concatLinesAndBody(timestamp.trim() + "\n" + nonce.trim() + "\n", rawBody);
        if (verifyAgainstAny(ordered, threeLine, sigBytes)) {
            return new NotifyVerifyOutcome(true, null);
        }
        if (!isBlank(appId) && !isBlank(serial)) {
            byte[] fiveLine = concatLinesAndBody(
                    appId.trim() + "\n" + serial.trim() + "\n" + timestamp.trim() + "\n" + nonce.trim() + "\n", rawBody);
            if (verifyAgainstAny(ordered, fiveLine, sigBytes)) {
                return new NotifyVerifyOutcome(true, null);
            }
        }
        return new NotifyVerifyOutcome(false, "网关证书签名验证失败");
    }

    public record NotifyVerifyOutcome(boolean verified, String failReason) {
    }

    private static String signBase64(PrivateKey privateKey, byte[] message) {
        try {
            Signature signer = Signature.getInstance(SIGN_ALGO);
            signer.initSign(privateKey);
            signer.update(message);
            return Base64.getEncoder().encodeToString(signer.sign());
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("RSA 私钥加签失败: " + e.getMessage(), e);
        }
    }

    private static boolean verifyAgainstAny(List<X509Certificate> certs, byte[] message, byte[] sigBytes) {
        for (X509Certificate cert : certs) {
            try {
                Signature verifier = Signature.getInstance(SIGN_ALGO);
                verifier.initVerify(cert.getPublicKey());
                verifier.update(message);
                if (verifier.verify(sigBytes)) {
                    return true;
                }
            } catch (GeneralSecurityException ignored) {
                // try next certificate in rotation pool
            }
        }
        return false;
    }

    private static List<X509Certificate> orderBySerial(List<X509Certificate> certs, String serialHeader) {
        if (isBlank(serialHeader) || certs.size() <= 1) {
            return certs;
        }
        String normalizedTarget = normalizeHex(serialHeader);
        List<X509Certificate> matched = new ArrayList<>();
        List<X509Certificate> rest = new ArrayList<>();
        for (X509Certificate cert : certs) {
            String hex = normalizeHex(cert.getSerialNumber().toString(16));
            String dec = cert.getSerialNumber().toString(10);
            if (hex.equalsIgnoreCase(normalizedTarget) || dec.equals(serialHeader.trim())) {
                matched.add(cert);
            } else {
                rest.add(cert);
            }
        }
        matched.addAll(rest);
        return matched;
    }

    private static String normalizeHex(String raw) {
        String s = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
        int i = 0;
        while (i < s.length() - 1 && s.charAt(i) == '0') {
            i++;
        }
        return s.substring(i);
    }

    private static byte[] concatLinesAndBody(String prefixWithNewlines, byte[] rawBody) {
        byte[] prefix = prefixWithNewlines.getBytes(StandardCharsets.UTF_8);
        byte[] result = new byte[prefix.length + rawBody.length + 1];
        System.arraycopy(prefix, 0, result, 0, prefix.length);
        System.arraycopy(rawBody, 0, result, prefix.length, rawBody.length);
        result[result.length - 1] = (byte) '\n';
        return result;
    }

    private static Map<String, String> parseAuthAttributes(String attrsRaw) {
        Map<String, String> attrs = new LinkedHashMap<>();
        int i = 0;
        int n = attrsRaw.length();
        while (i < n) {
            while (i < n && (attrsRaw.charAt(i) == ',' || Character.isWhitespace(attrsRaw.charAt(i)))) {
                i++;
            }
            int eq = attrsRaw.indexOf('=', i);
            if (eq < 0) {
                break;
            }
            String key = attrsRaw.substring(i, eq).trim();
            i = eq + 1;
            while (i < n && Character.isWhitespace(attrsRaw.charAt(i))) {
                i++;
            }
            String val;
            if (i < n && attrsRaw.charAt(i) == '"') {
                int endQuote = attrsRaw.indexOf('"', i + 1);
                if (endQuote < 0) {
                    val = attrsRaw.substring(i + 1);
                    i = n;
                } else {
                    val = attrsRaw.substring(i + 1, endQuote);
                    i = endQuote + 1;
                }
            } else {
                int comma = attrsRaw.indexOf(',', i);
                if (comma < 0) {
                    val = attrsRaw.substring(i).trim();
                    i = n;
                } else {
                    val = attrsRaw.substring(i, comma).trim();
                    i = comma + 1;
                }
            }
            attrs.put(key, val);
        }
        return attrs;
    }

    private static String firstHeader(Map<String, List<String>> headers, String name) {
        if (headers == null) {
            return null;
        }
        for (Map.Entry<String, List<String>> entry : headers.entrySet()) {
            if (entry.getKey() != null && entry.getKey().equalsIgnoreCase(name)
                    && entry.getValue() != null && !entry.getValue().isEmpty()) {
                return entry.getValue().getFirst();
            }
        }
        return null;
    }

    private static String headerIgnoreCase(Map<String, String> headers, String name) {
        if (headers == null) {
            return null;
        }
        for (Map.Entry<String, String> entry : headers.entrySet()) {
            if (entry.getKey() != null && entry.getKey().equalsIgnoreCase(name)) {
                return entry.getValue();
            }
        }
        return null;
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    private static byte[] wrapPkcs1InPkcs8(byte[] pkcs1Bytes) throws IOException {
        // PKCS#8 PrivateKeyInfo ::= SEQUENCE { version INTEGER(0), rsaAlgId SEQUENCE, privateKey OCTET STRING }
        byte[] version = new byte[] {0x02, 0x01, 0x00};
        byte[] rsaAlgId = new byte[] {
                0x30, 0x0D,
                0x06, 0x09, 0x2A, (byte) 0x86, 0x48, (byte) 0x86, (byte) 0xF7, 0x0D, 0x01, 0x01, 0x01,
                0x05, 0x00
        };
        byte[] octetKey = encodeDerTag(0x04, pkcs1Bytes);
        ByteArrayOutputStream inner = new ByteArrayOutputStream();
        inner.write(version);
        inner.write(rsaAlgId);
        inner.write(octetKey);
        return encodeDerTag(0x30, inner.toByteArray());
    }

    private static byte[] encodeDerTag(int tag, byte[] content) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        bos.write(tag);
        int len = content.length;
        if (len < 128) {
            bos.write(len);
        } else if (len < 256) {
            bos.write(0x81);
            bos.write(len);
        } else {
            bos.write(0x82);
            bos.write((len >> 8) & 0xFF);
            bos.write(len & 0xFF);
        }
        bos.write(content);
        return bos.toByteArray();
    }
}
