package com.liroam.shell.mp;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.Base64;
import java.util.Date;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.core.env.Environment;
import org.springframework.http.MediaType;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.liroam.shell.mp.MpProfileRawBodyFilter.RawBody;

import cn.lili.common.security.AuthUser;
import cn.lili.common.security.context.UserContext;
import cn.lili.common.security.enums.UserEnums;
import cn.lili.common.sensitive.SensitiveFilterScene;
import cn.lili.common.sensitive.SensitiveWordsHelper;
import cn.lili.modules.member.entity.dos.Member;
import cn.lili.modules.member.service.MemberService;

/**
 * 微信小程序会员头像与昵称读写服务：
 * 解决上游 {@code MemberServiceImpl.editOwn} 漏写 {@code face}、覆盖其余可空列、拒绝单字昵称，
 * 以及 {@code li_member.face VARCHAR(255)} 无法直接存 Base64 Data URL 与本地开发未配 OSS 的问题。
 */
public class MpProfileService {

    public static final String AVATAR_DIR_PROPERTY = "liroam.mp.avatar-dir";
    public static final String DEFAULT_AVATAR_DIR = "data/mp-avatars";
    public static final String AVATAR_URL_PREFIX = "/buyer/liroam/mp/avatars/";
    public static final int MAX_AVATAR_BYTES = 262_144;
    public static final int MAX_NICK_NAME_LENGTH = 32;
    public static final int MAX_EXTERNAL_URL_LENGTH = 250;

    static final Pattern AVATAR_FILE_NAME_PATTERN = Pattern.compile("^[a-f0-9]{64}\\.(jpg|png|webp)$");
    private static final Pattern DATA_URL_HEADER_PATTERN = Pattern.compile(
            "^data:image/(jpeg|jpg|png|webp);base64,([A-Za-z0-9+/=\\r\\n]+)$",
            Pattern.CASE_INSENSITIVE);
    private static final int MAX_DATA_URL_CHARS = 360_000;
    private static final Set<String> FORBIDDEN_URL_SUFFIXES = Set.of(
            ".svg", ".svgz", ".html", ".htm", ".xhtml", ".xml", ".js", ".mjs");
    private static final Set<String> DEV_OR_TEST_PROFILES = Set.of("dev", "test", "local");

    public record MpProfileVO(
            String id,
            String username,
            String nickName,
            String face,
            String mobile) {
    }

    public record AvatarContent(
            byte[] bytes,
            MediaType mediaType,
            String fileName) {
    }

    public static final class ProfileUnauthorizedException extends RuntimeException {
        public ProfileUnauthorizedException(String message) {
            super(message);
        }
    }

    public static final class ProfileBadRequestException extends RuntimeException {
        public ProfileBadRequestException(String message) {
            super(message);
        }
    }

    private final MemberService memberService;
    private final ObjectMapper objectMapper;
    private final Environment env;

    public MpProfileService(MemberService memberService, ObjectMapper objectMapper, Environment env) {
        this.memberService = Objects.requireNonNull(memberService, "memberService");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper");
        this.env = Objects.requireNonNull(env, "env");
    }

    public MpProfileVO updateProfile(RawBody rawBody) {
        AuthUser authUser = UserContext.getCurrentUser();
        if (authUser == null || authUser.getRole() != UserEnums.MEMBER || isBlank(authUser.getId())) {
            throw new ProfileUnauthorizedException("请先登录买家账号");
        }

        if (rawBody == null) {
            throw new ProfileBadRequestException("请提供需要更新的头像或昵称");
        }
        if (rawBody.overflow()) {
            throw new ProfileBadRequestException("头像图片大小不能超过 256KB");
        }
        if (rawBody.bytes() == null || rawBody.bytes().length == 0) {
            throw new ProfileBadRequestException("请至少填写昵称或上传头像");
        }

        JsonNode root;
        try {
            root = objectMapper.readTree(rawBody.bytes());
        } catch (IOException e) {
            throw new ProfileBadRequestException("请求体 JSON 格式不正确");
        }
        if (root == null || !root.isObject()) {
            throw new ProfileBadRequestException("请求体须为 JSON 对象");
        }

        String rawNick = extractOptionalStringField(root, "nickName", "昵称");
        String rawFace = extractOptionalStringField(root, "face", "头像");

        String cleanedNick = sanitizeNickName(rawNick);
        String resolvedFace = resolveAndStoreFace(rawFace);

        if (cleanedNick == null && resolvedFace == null) {
            throw new ProfileBadRequestException("请至少提供有效的昵称或头像");
        }

        Member member = memberService.getById(authUser.getId());
        if (member == null || Boolean.TRUE.equals(member.getDeleteFlag())) {
            throw new ProfileUnauthorizedException("会员不存在或已注销");
        }
        if (Boolean.FALSE.equals(member.getDisabled())) {
            throw new ProfileBadRequestException("账号已被禁用");
        }

        Member patch = new Member();
        patch.setId(member.getId());
        patch.setUpdateTime(new Date());
        if (cleanedNick != null) {
            patch.setNickName(cleanedNick);
            member.setNickName(cleanedNick);
        }
        if (resolvedFace != null) {
            patch.setFace(resolvedFace);
            member.setFace(resolvedFace);
        }
        memberService.updateById(patch);

        // 同步刷新当前请求上下文中的 AuthUser；GET /buyer/passport/member 直接按 username 查库并命中刚更新的 li_member
        if (cleanedNick != null) {
            authUser.setNickName(cleanedNick);
        }
        if (resolvedFace != null) {
            authUser.setFace(resolvedFace);
        }

        return new MpProfileVO(
                member.getId(),
                member.getUsername(),
                member.getNickName(),
                member.getFace(),
                member.getMobile());
    }

    /**
     * 读取公开头像文件字节：严格白名单正则校验文件名，拒绝任何路径穿越或非支持后缀。
     *
     * @return 命中时返回内容与精确 {@link MediaType}；文件不存在返回 {@code null}；文件名非法抛 {@link ProfileBadRequestException}
     */
    public AvatarContent readAvatar(String rawFileName) {
        if (rawFileName == null) {
            throw new ProfileBadRequestException("头像文件名无效");
        }
        String fileName = rawFileName.startsWith("/") ? rawFileName.substring(1) : rawFileName;
        if (!AVATAR_FILE_NAME_PATTERN.matcher(fileName).matches()) {
            throw new ProfileBadRequestException("头像文件名无效");
        }

        Path avatarDir = resolveAvatarDir();
        Path target = avatarDir.resolve(fileName).normalize();
        if (!avatarDir.equals(target.getParent())) {
            throw new ProfileBadRequestException("头像文件名无效");
        }
        if (!Files.isRegularFile(target)) {
            return null;
        }
        try {
            byte[] bytes = Files.readAllBytes(target);
            return new AvatarContent(bytes, mediaTypeForFileName(fileName), fileName);
        } catch (IOException e) {
            throw new IllegalStateException("读取头像文件失败", e);
        }
    }

    private String sanitizeNickName(String rawNick) {
        if (rawNick == null) {
            return null;
        }
        String trimmedRaw = rawNick.trim();
        if (trimmedRaw.isEmpty()) {
            return null;
        }

        StringBuilder sb = new StringBuilder(rawNick.length());
        rawNick.codePoints().forEach(cp -> {
            if (!Character.isISOControl(cp) && cp != '<' && cp != '>') {
                sb.appendCodePoint(cp);
            }
        });
        String cleaned = sb.toString().trim();
        if (cleaned.isEmpty()) {
            throw new ProfileBadRequestException("昵称包含不支持的字符");
        }
        if (cleaned.length() > MAX_NICK_NAME_LENGTH) {
            throw new ProfileBadRequestException("昵称长度须为 1 至 32 个字符");
        }
        String filtered = SensitiveWordsHelper.filter(SensitiveFilterScene.MEMBER, cleaned);
        return (filtered == null || filtered.isBlank()) ? cleaned : filtered.trim();
    }

    private String resolveAndStoreFace(String rawFace) {
        if (rawFace == null) {
            return null;
        }
        String trimmed = rawFace.trim();
        if (trimmed.isEmpty()) {
            return null;
        }

        if (trimmed.regionMatches(true, 0, "data:", 0, 5)) {
            return persistDataUrlAvatar(trimmed);
        }
        if (trimmed.startsWith(AVATAR_URL_PREFIX)) {
            String fileName = trimmed.substring(AVATAR_URL_PREFIX.length());
            if (!AVATAR_FILE_NAME_PATTERN.matcher(fileName).matches()) {
                throw new ProfileBadRequestException("头像路径格式无效");
            }
            return trimmed;
        }
        return validateExternalAvatarUrl(trimmed);
    }

    private String persistDataUrlAvatar(String dataUrl) {
        // 防御性兼容：若调用链路未挂 MpProfileRawBodyFilter 而经 XssFilter 转义了 + / =，仅在 data: 分支还原 Base64 合法字符
        String normalized = dataUrl.replace("&#43;", "+").replace("&#61;", "=");
        if (normalized.length() > MAX_DATA_URL_CHARS) {
            throw new ProfileBadRequestException("头像图片大小不能超过 256KB");
        }
        Matcher matcher = DATA_URL_HEADER_PATTERN.matcher(normalized);
        if (!matcher.matches()) {
            throw new ProfileBadRequestException("头像仅支持 JPEG、PNG 或 WebP 格式的 Base64 图片");
        }

        String b64 = matcher.group(2).replace("\r", "").replace("\n", "");
        byte[] decoded;
        try {
            decoded = Base64.getDecoder().decode(b64);
        } catch (IllegalArgumentException e) {
            throw new ProfileBadRequestException("头像 Base64 编码无效");
        }
        if (decoded.length == 0) {
            throw new ProfileBadRequestException("头像图片内容不能为空");
        }
        if (decoded.length > MAX_AVATAR_BYTES) {
            throw new ProfileBadRequestException("头像图片大小不能超过 256KB");
        }

        String ext = detectExtensionByMagic(decoded);
        if (ext == null) {
            throw new ProfileBadRequestException("头像文件头校验未通过，仅支持真实 JPEG、PNG 或 WebP 图片");
        }

        String sha256 = sha256Hex(decoded);
        String fileName = sha256 + "." + ext;
        writeAvatarAtomically(fileName, decoded);
        return AVATAR_URL_PREFIX + fileName;
    }

    private String validateExternalAvatarUrl(String url) {
        if (url.length() > MAX_EXTERNAL_URL_LENGTH) {
            throw new ProfileBadRequestException("头像链接长度不能超过 250 个字符");
        }
        for (int i = 0; i < url.length(); i++) {
            char c = url.charAt(i);
            if (Character.isWhitespace(c) || Character.isISOControl(c)
                    || c == '<' || c == '>' || c == '"' || c == '\'' || c == '\\') {
                throw new ProfileBadRequestException("头像链接包含非法字符");
            }
        }

        URI uri;
        try {
            uri = new URI(url);
        } catch (URISyntaxException e) {
            throw new ProfileBadRequestException("头像链接格式无效");
        }

        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
        if (host.isEmpty() || uri.getUserInfo() != null) {
            throw new ProfileBadRequestException("头像链接协议或主机不受支持");
        }

        if ("https".equals(scheme)) {
            // 允许标准 https 头像地址
        } else if ("http".equals(scheme) && isDevLocalHttpAllowed()
                && ("localhost".equals(host) || "127.0.0.1".equals(host))) {
            // 仅开发/测试环境允许本机回环 http 地址
        } else {
            throw new ProfileBadRequestException("头像链接仅支持 https 协议或站内头像路径");
        }

        String path = uri.getPath() == null ? "" : uri.getPath().toLowerCase(Locale.ROOT);
        for (String suffix : FORBIDDEN_URL_SUFFIXES) {
            if (path.endsWith(suffix)) {
                throw new ProfileBadRequestException("头像链接不支持 SVG 或网页脚本资源");
            }
        }
        return url;
    }

    private boolean isDevLocalHttpAllowed() {
        return Arrays.stream(env.getActiveProfiles())
                .map(p -> p.toLowerCase(Locale.ROOT))
                .anyMatch(DEV_OR_TEST_PROFILES::contains);
    }

    private Path resolveAvatarDir() {
        String configured = env.getProperty(AVATAR_DIR_PROPERTY, DEFAULT_AVATAR_DIR);
        String dir = (configured == null || configured.isBlank()) ? DEFAULT_AVATAR_DIR : configured.trim();
        return Path.of(dir).toAbsolutePath().normalize();
    }

    private void writeAvatarAtomically(String fileName, byte[] bytes) {
        Path avatarDir = resolveAvatarDir();
        try {
            Files.createDirectories(avatarDir);
            Path target = avatarDir.resolve(fileName).normalize();
            if (!avatarDir.equals(target.getParent())) {
                throw new ProfileBadRequestException("头像存储路径无效");
            }
            if (Files.isRegularFile(target) && Files.size(target) == bytes.length) {
                return;
            }
            Path tmp = Files.createTempFile(avatarDir, ".avatar-", ".tmp");
            try {
                Files.write(tmp, bytes);
                try {
                    Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                } catch (AtomicMoveNotSupportedException e) {
                    Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
                }
            } finally {
                Files.deleteIfExists(tmp);
            }
        } catch (IOException e) {
            throw new IllegalStateException("保存头像文件失败", e);
        }
    }

    static String detectExtensionByMagic(byte[] bytes) {
        if (bytes == null || bytes.length < 3) {
            return null;
        }
        // JPEG: FF D8 FF
        if ((bytes[0] & 0xFF) == 0xFF
                && (bytes[1] & 0xFF) == 0xD8
                && (bytes[2] & 0xFF) == 0xFF) {
            return "jpg";
        }
        // PNG: 89 50 4E 47 0D 0A 1A 0A
        if (bytes.length >= 8
                && (bytes[0] & 0xFF) == 0x89
                && bytes[1] == 0x50
                && bytes[2] == 0x4E
                && bytes[3] == 0x47
                && bytes[4] == 0x0D
                && bytes[5] == 0x0A
                && bytes[6] == 0x1A
                && bytes[7] == 0x0A) {
            return "png";
        }
        // WebP: "RIFF" .... "WEBP"
        if (bytes.length >= 12
                && bytes[0] == 'R' && bytes[1] == 'I' && bytes[2] == 'F' && bytes[3] == 'F'
                && bytes[8] == 'W' && bytes[9] == 'E' && bytes[10] == 'B' && bytes[11] == 'P') {
            return "webp";
        }
        return null;
    }

    private static MediaType mediaTypeForFileName(String fileName) {
        if (fileName.endsWith(".jpg")) {
            return MediaType.IMAGE_JPEG;
        }
        if (fileName.endsWith(".png")) {
            return MediaType.IMAGE_PNG;
        }
        if (fileName.endsWith(".webp")) {
            return MediaType.parseMediaType("image/webp");
        }
        throw new IllegalArgumentException("Unsupported avatar file: " + fileName);
    }

    private static String sha256Hex(byte[] bytes) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 不可用", e);
        }
    }

    private static String extractOptionalStringField(JsonNode root, String field, String label) {
        if (!root.has(field) || root.get(field).isNull()) {
            return null;
        }
        JsonNode node = root.get(field);
        if (!node.isTextual()) {
            throw new ProfileBadRequestException(label + "字段类型须为字符串");
        }
        return node.asText();
    }

    private static boolean isBlank(String val) {
        return val == null || val.isBlank();
    }
}
