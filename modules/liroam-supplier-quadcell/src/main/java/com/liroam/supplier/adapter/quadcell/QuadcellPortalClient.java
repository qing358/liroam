package com.liroam.supplier.adapter.quadcell;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import com.liroam.supplier.spi.Outcome;
import com.liroam.supplier.spi.SupplierCatalogPort.CreatePackageSpec;
import com.liroam.supplier.spi.SupplierCatalogPort.RemoteIdleCard;
import com.liroam.supplier.spi.SupplierCatalogPort.RemotePackage;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Quadcell MVNE-OSS 门户纯 HTTP 客户端（基于 Next.js Server Actions 协议）：
 * <ul>
 *   <li>登录获取并缓存 {@code auth} Cookie，遇到 401 或会话失效时自动重登一次；</li>
 *   <li>调用 {@code addDataPackageAction} 在线创建单国或多国数据流量包（自动补齐 {@code <webId>-} 前缀）；</li>
 *   <li>调用 {@code getSimProfilesAction} 分页拉取 {@code status=1}（已分配未开订）空闲卡。</li>
 * </ul>
 */
final class QuadcellPortalClient {

    private static final String LOGIN_ACTION = "60bfa78268273f9e92d420b15437067cb675098cf9";
    private static final String ADD_DATA_PACKAGE_ACTION = "70ee73234532bd7eaee7020b659131bc26a3498daa";
    private static final String GET_SIM_PROFILES_ACTION = "404a4cc3348fc49ef30a025fd2568a89243c919c7e";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final QuadcellProperties properties;
    private final HttpClient http;
    private volatile String cachedCookie;

    QuadcellPortalClient(QuadcellProperties properties, HttpClient http) {
        this.properties = properties;
        this.http = http;
    }

    Outcome<RemotePackage> createPackage(CreatePackageSpec spec) {
        if (!properties.hasOssCredentials()) {
            return Outcome.rejected("OSS_NOT_CONFIGURED", "未配置上游门户凭证（LIROAM_QUADCELL_OSS_*）");
        }
        if (spec == null || spec.codeSuffix() == null || spec.codeSuffix().isBlank()) {
            return Outcome.rejected("BAD_REQUEST", "套餐编码后缀不能为空");
        }
        if (spec.name() == null || spec.name().isBlank()) {
            return Outcome.rejected("BAD_REQUEST", "套餐名称不能为空");
        }
        if (spec.dataMb() <= 0 || spec.validityDays() <= 0) {
            return Outcome.rejected("BAD_REQUEST", "流量与有效天数须大于 0");
        }
        if (spec.areaCodes() == null || spec.areaCodes().isEmpty()) {
            return Outcome.rejected("BAD_REQUEST", "至少选择一个国家/地区码");
        }

        String webId = properties.getOssWebId().strip();
        String suffix = spec.codeSuffix().strip();
        if (suffix.toLowerCase(Locale.ROOT).startsWith(webId.toLowerCase(Locale.ROOT) + "-")) {
            suffix = suffix.substring(webId.length() + 1);
        }
        if (suffix.length() < 3 || suffix.length() > 20) {
            return Outcome.rejected("BAD_REQUEST", "套餐编码后缀（不含 " + webId + "- 前缀）长度须在 3~20 位之间");
        }

        String quotaStr;
        int quotaUnit;
        if (spec.dataMb() >= 1024 && spec.dataMb() % 1024 == 0 && (spec.dataMb() / 1024) < 1000) {
            quotaStr = String.valueOf(spec.dataMb() / 1024);
            quotaUnit = 3; // GB
        } else if (spec.dataMb() < 1000) {
            quotaStr = String.valueOf(spec.dataMb());
            quotaUnit = 2; // MB
        } else {
            quotaStr = BigDecimal.valueOf(spec.dataMb())
                    .divide(BigDecimal.valueOf(1024), 2, RoundingMode.HALF_UP)
                    .stripTrailingZeros()
                    .toPlainString();
            quotaUnit = 3; // GB
        }

        List<String> lowerAreas = spec.areaCodes().stream()
                .filter(a -> a != null && !a.isBlank())
                .map(a -> a.strip().toLowerCase(Locale.ROOT))
                .distinct()
                .toList();
        List<String> upperAreas = lowerAreas.stream()
                .map(a -> a.toUpperCase(Locale.ROOT))
                .toList();

        ObjectNode state = JSON.createObjectNode();
        state.put("code", suffix);
        state.put("name", spec.name().strip());
        ArrayNode areasNode = state.putArray("areaCodes");
        lowerAreas.forEach(areasNode::add);
        state.put("quotaType", 1);
        state.put("quota", quotaStr);
        state.put("quotaUnit", quotaUnit);
        state.put("vType", 1);
        state.put("vPrd", String.valueOf(spec.validityDays()));
        state.put("dTrim", 1);
        state.put("vRTimeEnable", false);
        state.put("recurType", 0);
        state.put("pvrLblSetting", false);
        state.put("apnSetting", false);
        ArrayNode pcrfs = state.putArray("pcrfs");
        pcrfs.addObject().put("thld", 0).put("thldUnit", 0).put("spd", -1).put("spdUnit", 1);
        for (int i = 0; i < 4; i++) {
            pcrfs.addObject().put("thldUnit", 2).put("spdUnit", 1);
        }

        String boundary = "----LiroamOssBoundary" + UUID.randomUUID().toString().replace("-", "");
        String body = multipart(boundary, List.of(
                new Part("1", state.toString()),
                new Part("_2_code", suffix),
                new Part("_2_name", spec.name().strip()),
                new Part("_2_quota", quotaStr),
                new Part("_2_quotaUnit", String.valueOf(quotaUnit)),
                new Part("_2_vPrd", String.valueOf(spec.validityDays())),
                new Part("_2_dTrim", "1"),
                new Part("0", "[\"$1\",null,\"$K2\"]")
        ));

        Outcome<JsonNode> actionOutcome = callActionWithRelogin(
                "/data-package",
                ADD_DATA_PACKAGE_ACTION,
                "multipart/form-data; boundary=" + boundary,
                body);
        if (!(actionOutcome instanceof Outcome.Ok<JsonNode>(JsonNode payload))) {
            @SuppressWarnings("unchecked")
            Outcome<RemotePackage> cast = (Outcome<RemotePackage>) (Outcome<?>) actionOutcome;
            return cast;
        }
        if (!payload.path("success").asBoolean(false)) {
            String errMsg = extractFlightErrors(payload);
            return Outcome.rejected("OSS_CREATE_FAILED", "上游建包拒绝：" + errMsg);
        }
        String fullCode = webId + "-" + suffix;
        return Outcome.ok(new RemotePackage(fullCode, spec.name().strip(), spec.dataMb(), spec.validityDays(), upperAreas));
    }

    Outcome<List<RemoteIdleCard>> listIdleCards() {
        if (!properties.hasOssCredentials()) {
            return Outcome.rejected("OSS_NOT_CONFIGURED", "未配置上游门户凭证（LIROAM_QUADCELL_OSS_*）");
        }
        List<RemoteIdleCard> result = new ArrayList<>();
        int page = 0;
        int ttlPage = 1;
        while (page < ttlPage && page < 50) {
            ObjectNode req = JSON.createObjectNode();
            req.putObject("filter")
                    .put("mode", "LIST")
                    .put("status", "1")
                    .put("page", String.valueOf(page))
                    .put("page_size", "100");
            String body = "[" + req.toString() + "]";

            Outcome<JsonNode> actionOutcome = callActionWithRelogin(
                    "/sim-info",
                    GET_SIM_PROFILES_ACTION,
                    "text/plain;charset=UTF-8",
                    body);
            if (!(actionOutcome instanceof Outcome.Ok<JsonNode>(JsonNode payload))) {
                @SuppressWarnings("unchecked")
                Outcome<List<RemoteIdleCard>> cast = (Outcome<List<RemoteIdleCard>>) (Outcome<?>) actionOutcome;
                return cast;
            }
            JsonNode data = payload.path("data");
            if (data.isMissingNode() || data.isNull()) {
                String errMsg = extractFlightErrors(payload);
                return Outcome.rejected("OSS_QUERY_FAILED", "拉取上游空闲卡失败：" + errMsg);
            }
            ttlPage = Math.max(1, data.path("ttlPage").asInt(1));
            JsonNode datas = data.path("datas");
            if (datas.isArray()) {
                for (JsonNode row : datas.values()) {
                    if (row.path("status").asInt(0) != 1) {
                        continue;
                    }
                    String iccid = row.path("iccid").asString("").strip();
                    if (iccid.isEmpty()) {
                        continue;
                    }
                    String pvrLbl = row.path("pvrLbl").asString(null);
                    int sType = row.path("sType").asInt(1);
                    String form = switch (sType) {
                        case 2 -> "ESIM";
                        case 0 -> "SOFT";
                        default -> "PHYSICAL";
                    };
                    result.add(new RemoteIdleCard(iccid, form, pvrLbl));
                }
            }
            page++;
        }
        return Outcome.ok(List.copyOf(result));
    }

    private Outcome<JsonNode> callActionWithRelogin(String path, String actionId, String contentType, String body) {
        Outcome<String> cookieOutcome = ensureLoggedIn(false);
        if (!(cookieOutcome instanceof Outcome.Ok<String>(String cookie))) {
            @SuppressWarnings("unchecked")
            Outcome<JsonNode> cast = (Outcome<JsonNode>) (Outcome<?>) cookieOutcome;
            return cast;
        }
        Outcome<JsonNode> firstTry = sendFlightAction(path, actionId, contentType, body, cookie);
        if (firstTry instanceof Outcome.Rejected<JsonNode> rejected && "OSS_UNAUTHORIZED".equals(rejected.code())) {
            Outcome<String> relogin = ensureLoggedIn(true);
            if (!(relogin instanceof Outcome.Ok<String>(String newCookie))) {
                @SuppressWarnings("unchecked")
                Outcome<JsonNode> cast = (Outcome<JsonNode>) (Outcome<?>) relogin;
                return cast;
            }
            return sendFlightAction(path, actionId, contentType, body, newCookie);
        }
        return firstTry;
    }

    private Outcome<JsonNode> sendFlightAction(String path, String actionId, String contentType, String body, String cookie) {
        HttpRequest request = HttpRequest.newBuilder(URI.create(ossBaseUrl() + path))
                .timeout(properties.getReadTimeout())
                .header("Accept", "text/x-component")
                .header("Next-Action", actionId)
                .header("Content-Type", contentType)
                .header("Cookie", cookie)
                .POST(BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .build();
        try {
            HttpResponse<String> response = http.send(request, BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() == 401 || response.statusCode() == 403) {
                return Outcome.rejected("OSS_UNAUTHORIZED", "门户会话已过期");
            }
            if (response.statusCode() != 200) {
                return Outcome.retryable("门户 HTTP " + response.statusCode(), null);
            }
            JsonNode line1 = parseFlightLine1(response.body());
            if (line1 == null) {
                return Outcome.rejected("OSS_UNAUTHORIZED", "门户未返回有效组件响应，可能需重新登录");
            }
            return Outcome.ok(line1);
        } catch (IOException e) {
            return Outcome.retryable("门户连接异常 " + e.getClass().getSimpleName(), null);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Outcome.retryable("门户调用被中断", null);
        }
    }

    private synchronized Outcome<String> ensureLoggedIn(boolean forceRefresh) {
        if (!forceRefresh && cachedCookie != null && !cachedCookie.isBlank()) {
            return Outcome.ok(cachedCookie);
        }
        String boundary = "----LiroamOssLogin" + UUID.randomUUID().toString().replace("-", "");
        String body = multipart(boundary, List.of(
                new Part("_1_webId", properties.getOssWebId().strip()),
                new Part("_1_loginId", properties.getOssLoginId().strip()),
                new Part("_1_pwd", properties.getOssPassword()),
                new Part("0", "[null,\"$K1\"]")
        ));
        HttpRequest request = HttpRequest.newBuilder(URI.create(ossBaseUrl() + "/login"))
                .timeout(properties.getReadTimeout())
                .header("Accept", "text/x-component")
                .header("Next-Action", LOGIN_ACTION)
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .POST(BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .build();
        try {
            HttpResponse<String> response = http.send(request, BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() != 200) {
                return Outcome.rejected("OSS_LOGIN_FAILED", "上游门户登录 HTTP " + response.statusCode());
            }
            JsonNode line1 = parseFlightLine1(response.body());
            if (line1 == null || !line1.path("success").asBoolean(false)) {
                String err = line1 != null ? extractFlightErrors(line1) : "响应格式异常";
                return Outcome.rejected("OSS_LOGIN_FAILED", "上游门户登录失败：" + err);
            }
            List<String> setCookies = response.headers().allValues("Set-Cookie");
            String authCookie = setCookies.stream()
                    .map(c -> c.split(";", 2)[0].strip())
                    .filter(c -> c.startsWith("auth="))
                    .findFirst()
                    .orElse(null);
            if (authCookie == null) {
                return Outcome.rejected("OSS_LOGIN_FAILED", "上游门户登录成功但未返回 auth Cookie");
            }
            this.cachedCookie = authCookie;
            return Outcome.ok(authCookie);
        } catch (IOException e) {
            return Outcome.retryable("上游门户登录网络异常 " + e.getClass().getSimpleName(), null);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Outcome.retryable("上游门户登录被中断", null);
        }
    }

    private String ossBaseUrl() {
        String url = properties.getOssUrl().strip();
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }

    private static JsonNode parseFlightLine1(String body) {
        if (body == null || body.isBlank()) {
            return null;
        }
        for (String line : body.split("\\r?\\n")) {
            if (line.startsWith("1:")) {
                String jsonPart = line.substring(2).strip();
                try {
                    return JSON.readTree(jsonPart);
                } catch (JacksonException ignored) {
                    return null;
                }
            }
        }
        return null;
    }

    private static String extractFlightErrors(JsonNode node) {
        JsonNode errors = node.path("errors");
        if (errors.isArray() && !errors.isEmpty()) {
            List<String> msgs = new ArrayList<>();
            errors.values().forEach(e -> msgs.add(e.asString(e.toString())));
            return String.join("; ", msgs);
        }
        return node.toString();
    }

    private record Part(String name, String value) {
    }

    private static String multipart(String boundary, List<Part> parts) {
        StringBuilder sb = new StringBuilder();
        for (Part part : parts) {
            sb.append("--").append(boundary).append("\r\n");
            sb.append("Content-Disposition: form-data; name=\"").append(part.name()).append("\"\r\n\r\n");
            sb.append(part.value()).append("\r\n");
        }
        sb.append("--").append(boundary).append("--\r\n");
        return sb.toString();
    }
}
