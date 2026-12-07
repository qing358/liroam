package com.liroam.supplier.adapter.quadcell;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.liroam.supplier.spi.CardRef;
import com.liroam.supplier.spi.contract.UpstreamFixture;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * 桩上游：按 Open API v1.3.3 的路径、请求头、报文与 §7 错误码回放，状态校验照文档「驗證」一栏。
 * 适配器每次调用读 {@link QuadcellProperties#getBaseUrl()}，连接失败靠临时指向一个已关闭的端口模拟。
 */
public final class QuadcellStubUpstream implements UpstreamFixture, AutoCloseable {

    public static final String API_KEY = "stub-api-key-not-a-secret";
    public static final String PREFIX = "/open-api/1.0";
    public static final String BASE_PACK = "DATAPKG01";
    public static final String TOPUP_PACK = "DATAPKG02";
    /** 桩的读超时放宽到秒级：本机满载时桩线程调度也会慢过几百毫秒，超时语义由 {@link #TIMEOUT_PROBE_READ_TIMEOUT} 单独验证。 */
    public static final Duration READ_TIMEOUT = Duration.ofSeconds(5);
    public static final Duration TIMEOUT_PROBE_READ_TIMEOUT = Duration.ofMillis(300);
    private static final Duration TIMEOUT_PROBE_REPLY_DELAY = Duration.ofSeconds(2);

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Map<String, Double> PACK_QUOTA_MB = Map.of(BASE_PACK, 3072.0, TOPUP_PACK, 1024.0);
    private static final Pattern ROUTE = Pattern.compile("^" + PREFIX + "/sim-profile/([^/]+)(/package|/suspend|/resume)?$");

    public record Recorded(String method, String path, Map<String, String> headers, String body) {
        public JsonNode json() {
            return JSON.readTree(body);
        }
    }

    record Scripted(int status, Map<String, String> headers, String body) {
    }

    static final class Profile {
        volatile int status = 2;
        final List<ObjectNode> packs = new CopyOnWriteArrayList<>();
    }

    private final HttpServer server;
    private final QuadcellProperties properties;
    private final String liveBaseUrl;
    private final String liveOssUrl;
    private final Map<String, Profile> profiles = new ConcurrentHashMap<>();
    private final List<Recorded> requests = new CopyOnWriteArrayList<>();
    private final List<ObjectNode> customDataPackages = new CopyOnWriteArrayList<>();
    private final AtomicReference<Failure> nextFailure = new AtomicReference<>();
    private final AtomicReference<Scripted> nextScripted = new AtomicReference<>();
    private final AtomicLong seq = new AtomicLong();

    private QuadcellStubUpstream(HttpServer server, QuadcellProperties properties) {
        this.server = server;
        this.properties = properties;
        this.liveOssUrl = "http://127.0.0.1:" + server.getAddress().getPort();
        this.liveBaseUrl = this.liveOssUrl + PREFIX;
        properties.setBaseUrl(liveBaseUrl);
    }

    public String liveOssUrl() {
        return liveOssUrl;
    }

    public static QuadcellStubUpstream start() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.setExecutor(Executors.newCachedThreadPool(r -> {
                Thread t = new Thread(r, "quadcell-stub");
                t.setDaemon(true);
                return t;
            }));
            QuadcellProperties properties = new QuadcellProperties();
            properties.setApiKey(API_KEY);
            properties.setDefaultMode(1);
            properties.setReadTimeout(READ_TIMEOUT);
            properties.setConnectTimeout(Duration.ofSeconds(2));
            QuadcellStubUpstream stub = new QuadcellStubUpstream(server, properties);
            server.createContext("/", stub::handle);
            server.start();
            return stub;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    public QuadcellProperties properties() {
        return properties;
    }

    public List<Recorded> requests() {
        return List.copyOf(requests);
    }

    public Recorded lastRequest() {
        return requests.getLast();
    }

    /** 下一次请求原样回这段响应，不动上游状态。 */
    void script(int status, Map<String, String> headers, String body) {
        nextScripted.set(new Scripted(status, headers, body));
    }

    public int status(String iccid) {
        return profiles.get(iccid).status;
    }

    void setStatus(String iccid, int status) {
        profiles.get(iccid).status = status;
    }

    @Override
    public void close() {
        server.stop(0);
    }

    // ---- UpstreamFixture ----

    @Override
    public void reset() {
        profiles.clear();
        requests.clear();
        customDataPackages.clear();
        nextFailure.set(null);
        nextScripted.set(null);
        properties.setBaseUrl(liveBaseUrl);
    }

    @Override
    public String idleIccid() {
        String iccid = String.format("8985200%012d", seq.incrementAndGet());
        profiles.put(iccid, new Profile());
        return iccid;
    }

    @Override
    public void failNext(Failure failure) {
        if (failure == Failure.CONNECT_FAILED) {
            properties.setBaseUrl("http://127.0.0.1:" + closedPort() + PREFIX);
            return;
        }
        if (failure == Failure.TIMEOUT_AFTER_SEND) {
            properties.setReadTimeout(TIMEOUT_PROBE_READ_TIMEOUT);
        }
        nextFailure.set(failure);
    }

    /** 上游不收请求号，无从按请求号计数；声明了幂等键的适配器才会用到。 */
    @Override
    public int effectiveProvisions(String requestNo) {
        throw new UnsupportedOperationException("上游不收请求号");
    }

    @Override
    public void activate(CardRef card) {
        profiles.get(card.iccid()).status = 4;
    }

    @Override
    public ExpectedUsage seedUsage(CardRef card) {
        ObjectNode pack = profiles.get(card.iccid()).packs.getFirst();
        pack.put("iQuota", 3072.0);
        pack.put("rQuota", 1024.5);
        pack.put("actDate", " 2026-11-20T10:00:00+08:00");
        pack.put("expDate", "2026-12-01T23:59:59+08:00");
        pack.put("status", 2);
        return new ExpectedUsage(Math.round(1024.5 * 1024 * 1024), java.time.Instant.parse("2026-12-01T15:59:59Z"), "2026-12-01T23:59:59+08:00");
    }

    @Override
    public String baseOfferingCode() {
        return BASE_PACK;
    }

    @Override
    public String topUpOfferingCode() {
        return TOPUP_PACK;
    }

    @Override
    public SignedCallback validCallback(CardRef card) {
        throw new UnsupportedOperationException("上游无回调");
    }

    @Override
    public SignedCallback tamperedCallback(CardRef card) {
        throw new UnsupportedOperationException("上游无回调");
    }

    // ---- HTTP ----

    private void handle(HttpExchange ex) throws IOException {
        String body;
        try (InputStream in = ex.getRequestBody()) {
            body = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        Map<String, String> headers = new ConcurrentHashMap<>();
        ex.getRequestHeaders().forEach((k, v) -> headers.put(k.toLowerCase(), String.join(",", v)));
        String path = ex.getRequestURI().getPath();
        requests.add(new Recorded(ex.getRequestMethod(), path, Map.copyOf(headers), body));

        Scripted scripted = nextScripted.getAndSet(null);
        if (scripted != null) {
            scripted.headers().forEach((k, v) -> ex.getResponseHeaders().add(k, v));
            send(ex, scripted.status(), scripted.body());
            return;
        }
        if (path.equals("/login") || path.equals("/data-package") || path.equals("/service-profile")
                || path.equals("/sim-info") || path.equals("/sim-data-usage") || path.equals("/package-order-summary")) {
            handleOssPortal(ex, path, headers, body);
            return;
        }
        if (!API_KEY.equals(headers.get("x-api-key"))) {
            send(ex, 401, "");
            return;
        }
        Failure failure = nextFailure.getAndSet(null);
        if (failure != null) {
            switch (failure) {
                case THROTTLED -> {
                    send(ex, 429, "");
                    return;
                }
                case SERVER_ERROR -> {
                    send(ex, 503, "");
                    return;
                }
                case BAD_REQUEST -> {
                    send(ex, 400, error(1000, "mode", "Invalid value", path));
                    return;
                }
                case UNREGISTERED_CODE -> {
                    send(ex, 400, error(7777, "", "Something new", path));
                    return;
                }
                default -> {
                }
            }
        }
        Reply reply = route(ex.getRequestMethod(), path, body);
        if (failure == Failure.TIMEOUT_AFTER_SEND) {
            sleep(TIMEOUT_PROBE_REPLY_DELAY);
            properties.setReadTimeout(READ_TIMEOUT);
        }
        ex.getResponseHeaders().add("requestId", "req-" + seq.incrementAndGet());
        send(ex, reply.status(), reply.body());
    }

    private record Reply(int status, String body) {
    }

    private Reply route(String method, String path, String body) {
        if ("GET".equals(method) && (PREFIX + "/service-profiles").equals(path)) {
            return new Reply(200, serviceProfilesJson());
        }
        if ("GET".equals(method) && (PREFIX + "/data-packages").equals(path)) {
            return new Reply(200, dataPackagesJson());
        }
        Matcher m = ROUTE.matcher(path);
        if (!m.matches()) {
            return new Reply(404, "");
        }
        String id = m.group(1);
        String action = m.group(2) == null ? "" : m.group(2);
        Profile p = profiles.get(id);
        if (p == null) {
            return new Reply(404, error(1060, "iccid", "No record found", path));
        }
        JsonNode req = body.isBlank() ? JSON.createObjectNode() : JSON.readTree(body);
        return switch (method + " " + action) {
            case "GET " -> new Reply(200, detail(id, p));
            case "POST " -> addSubscription(p, req, path);
            case "POST /package" -> addPackage(p, req, path);
            case "POST /suspend" -> transition(p, 4, 5, p.status == 5 ? 2006 : 2004, path);
            case "POST /resume" -> transition(p, 5, 4, 1000, path);
            case "DELETE " -> terminate(p, path);
            default -> new Reply(404, "");
        };
    }

    private Reply addSubscription(Profile p, JsonNode req, String path) {
        if (p.status != 2) {
            return new Reply(400, error(2002, "iccid", "SIM profile has added subscription already", path));
        }
        if (!req.path("mode").isNumber()) {
            return new Reply(400, error(1001, "mode", "Input value is required", path));
        }
        String packCode = req.path("pack").path("packCode").asString("");
        if (!PACK_QUOTA_MB.containsKey(packCode)) {
            return new Reply(400, error(1060, "packCode", "No record found", path));
        }
        p.status = 3;
        return new Reply(200, packIdBody(p, packCode));
    }

    private Reply addPackage(Profile p, JsonNode req, String path) {
        if (p.status != 3 && p.status != 4) {
            int code = switch (p.status) {
                case 2 -> 2003;
                case 5 -> 2006;
                default -> 2007;
            };
            return new Reply(400, error(code, "iccid", "SIM profile state", path));
        }
        String packCode = req.path("packCode").asString("");
        if (!PACK_QUOTA_MB.containsKey(packCode)) {
            return new Reply(400, error(1060, "packCode", "No record found", path));
        }
        return new Reply(200, packIdBody(p, packCode));
    }

    private Reply transition(Profile p, int from, int to, int code, String path) {
        if (p.status != from) {
            return new Reply(400, error(code, "iccid", "SIM profile state", path));
        }
        p.status = to;
        return new Reply(200, "");
    }

    private Reply terminate(Profile p, String path) {
        if (p.status != 3 && p.status != 4 && p.status != 5) {
            return new Reply(400, error(2003, "iccid", "SIM profile does not add subscription yet", path));
        }
        p.status = 2;
        p.packs.clear();
        return new Reply(200, "");
    }

    private String packIdBody(Profile p, String packCode) {
        String packId = String.format("69ba6aec%016x", seq.incrementAndGet());
        ObjectNode pack = JSON.createObjectNode();
        pack.put("packId", packId);
        pack.put("packCode", packCode);
        pack.put("iQuota", PACK_QUOTA_MB.get(packCode));
        pack.put("rQuota", PACK_QUOTA_MB.get(packCode));
        pack.putNull("actDate");
        pack.putNull("expDate");
        pack.put("priority", "M");
        pack.put("status", 1);
        pack.put("statusDesc", "Not Activate");
        p.packs.add(pack);
        return JSON.createObjectNode().put("packId", packId).toString();
    }

    private static String detail(String iccid, Profile p) {
        ObjectNode d = JSON.createObjectNode();
        d.put("imsi", "454120000" + iccid.substring(iccid.length() - 6));
        d.put("iccid", iccid);
        d.put("msisdn", "85290" + iccid.substring(iccid.length() - 6));
        d.putArray("imeis").add("3567890123" + iccid.substring(iccid.length() - 5));
        d.put("resType", "45412");
        d.put("svcCode", "PROF01");
        d.put("mode", 1);
        d.put("status", p.status);
        d.put("statusDesc", switch (p.status) {
            case 2 -> "Idle";
            case 3 -> "Provisioned";
            case 4 -> "Activated";
            case 5 -> "Suspended";
            default -> "Expired";
        });
        ArrayNode packs = d.putArray("packs");
        new ArrayList<>(p.packs).forEach(pack -> packs.add(pack.deepCopy()));
        return d.toString();
    }

    private String serviceProfilesJson() {
        return """
                {"page":0,"pageSize":50,"ttlPage":1,"ttlRec":2,"datas":[
                  {"code":"500","name":"DataOnly(4G)","resTypes":["45407_D"],"services":["data"],"areaCodes":["ALL"]},
                  {"code":"501","name":"DataOnly(5G)","resTypes":["45407_D"],"services":["data"],"areaCodes":["ALL"]}
                ]}""";
    }

    private String dataPackagesJson() {
        ObjectNode root = JSON.createObjectNode().put("page", 0).put("pageSize", 50).put("ttlPage", 1);
        ArrayNode datas = root.putArray("datas");
        ObjectNode p1 = datas.addObject().put("code", BASE_PACK).put("name", "香港3GB套餐");
        p1.putArray("areaCodes").add("HK");
        p1.putObject("quota").put("value", 3).put("unit", "GB");
        p1.putObject("validity").put("type", 1).put("period", 7).put("unit", "天").put("mode", 1);
        ObjectNode p2 = datas.addObject().put("code", TOPUP_PACK).put("name", "日本100MB测试包");
        p2.putArray("areaCodes").add("JP");
        p2.putObject("quota").put("value", 100).put("unit", "MB");
        p2.putObject("validity").put("type", 1).put("period", 1).put("unit", "天").put("mode", 1);
        customDataPackages.forEach(pkg -> datas.add(pkg.deepCopy()));
        root.put("ttlRec", datas.size());
        return root.toString();
    }

    private void handleOssPortal(HttpExchange ex, String path, Map<String, String> headers, String body) throws IOException {
        if ("/login".equals(path)) {
            if (body.contains("imgint") && body.contains("imgint-admin") && body.contains("stub-oss-pass")) {
                ex.getResponseHeaders().add("Set-Cookie", "auth=stub-session-token; Path=/; HttpOnly");
                sendFlight(ex, 200, "0:{\"a\":\"$@1\"}\n1:{\"success\":true,\"isReLogin\":false}\n");
            } else {
                sendFlight(ex, 200, "0:{\"a\":\"$@1\"}\n1:{\"success\":false,\"errors\":[\"Invalid credentials\"]}\n");
            }
            return;
        }
        String cookie = headers.getOrDefault("cookie", "");
        if (!cookie.contains("auth=stub-session-token")) {
            sendFlight(ex, 401, "0:{\"a\":\"$@1\"}\n1:{\"errors\":[\"Unauthorized\"]}\n");
            return;
        }
        if ("/data-package".equals(path)) {
            // Parse first line or multipart JSON for state object J
            Matcher codeMatch = Pattern.compile("\"code\":\"([^\"]+)\"").matcher(body);
            Matcher nameMatch = Pattern.compile("name=\"_2_name\"\\r?\\n\\r?\\n([^\\r\\n]+)").matcher(body);
            Matcher quotaMatch = Pattern.compile("\"quota\":\"?([0-9.]+)\"?").matcher(body);
            Matcher unitMatch = Pattern.compile("\"quotaUnit\":(\\d+)").matcher(body);
            Matcher vPrdMatch = Pattern.compile("\"vPrd\":\"?(\\d+)\"?").matcher(body);
            Matcher areasMatch = Pattern.compile("\"areaCodes\":\\[([^\\]]+)\\]").matcher(body);
            String suffix = codeMatch.find() ? codeMatch.group(1) : "NEW";
            String fullCode = suffix.startsWith("imgint-") ? suffix : "imgint-" + suffix;
            String name = nameMatch.find() ? nameMatch.group(1).trim() : fullCode;
            double qVal = quotaMatch.find() ? Double.parseDouble(quotaMatch.group(1)) : 100;
            int qUnit = unitMatch.find() ? Integer.parseInt(unitMatch.group(1)) : 2;
            int days = vPrdMatch.find() ? Integer.parseInt(vPrdMatch.group(1)) : 1;
            ObjectNode created = JSON.createObjectNode().put("code", fullCode).put("name", name);
            ArrayNode areas = created.putArray("areaCodes");
            if (areasMatch.find()) {
                for (String raw : areasMatch.group(1).split(",")) {
                    String c = raw.replace("\"", "").trim().toUpperCase();
                    if (!c.isEmpty()) areas.add(c);
                }
            }
            created.putObject("quota").put("value", qVal).put("unit", qUnit == 3 ? "GB" : "MB");
            created.putObject("validity").put("type", 1).put("period", days).put("unit", "天").put("mode", 1);
            customDataPackages.add(created);
            sendFlight(ex, 200, "0:{\"a\":\"$@1\"}\n1:{\"success\":true,\"data\":{\"code\":\"" + fullCode + "\"}}\n");
            return;
        }
        if ("/service-profile".equals(path)) {
            Matcher nameMatch = Pattern.compile("\"name\":\"([^\"]+)\"").matcher(body);
            String name = nameMatch.find() ? nameMatch.group(1) : "CustomProfile";
            String assignedCode = Long.toString(502L + seq.incrementAndGet());
            sendFlight(ex, 200, "0:{\"a\":\"$@1\"}\n1:{\"success\":true,\"data\":{\"code\":\"" + assignedCode + "\",\"name\":\"" + name + "\"}}\n");
            return;
        }
        if ("/sim-info".equals(path)) {
            ArrayNode datas = JSON.createArrayNode();
            profiles.forEach((iccid, p) -> {
                // In OSS Portal, status=1 means Assigned/Idle (not yet subscribed), status=3 means Provisioned
                int ossStatus = p.status == 2 ? 1 : p.status;
                if (body.contains("\"status\":\"1\"") && ossStatus != 1) {
                    return;
                }
                ObjectNode item = datas.addObject();
                item.put("iccid", iccid);
                item.put("imsi", "454070059" + iccid.substring(iccid.length() - 6));
                item.put("pvrLbl", "45407_D");
                item.put("sType", iccid.endsWith("2") ? 2 : 1);
                item.put("status", ossStatus);
                long usedMb = 0;
                for (ObjectNode pack : p.packs) {
                    double iq = pack.path("iQuota").asDouble(0);
                    double rq = pack.path("rQuota").asDouble(iq);
                    if (iq > rq) {
                        usedMb += Math.round(iq - rq);
                    }
                }
                item.put("dataUsageMb", usedMb);
                item.put("voiceMinutes", p.status == 4 ? 12 : 0);
                item.put("smsCount", p.status == 4 ? 5 : 0);
            });
            ObjectNode resp = JSON.createObjectNode();
            resp.putObject("data").put("page", 0).put("pageSize", 100).put("ttlPage", 2).put("ttlRec", datas.size()).set("datas", datas);
            sendFlight(ex, 200, "0:{\"a\":\"$@1\"}\n1:" + resp.toString() + "\n");
            return;
        }
        if ("/dashboard".equals(path)) {
            String nextAction = headers.getOrDefault("next-action", "");
            if ("008baef3bee7fddcc88c884df8d7bec1872c2c7dc5".equals(nextAction)) {
                int all = profiles.size();
                int idle = 0;
                int prov = 0;
                int act = 0;
                int susp = 0;
                for (Profile p : profiles.values()) {
                    switch (p.status) {
                        case 1, 2 -> idle++;
                        case 3 -> prov++;
                        case 4 -> act++;
                        case 5 -> susp++;
                        default -> {
                        }
                    }
                }
                ObjectNode resp = JSON.createObjectNode();
                ArrayNode stat = resp.putObject("data").putArray("stat");
                stat.addObject().put("name", "all").put("value", all);
                stat.addObject().put("name", "idle").put("value", idle);
                stat.addObject().put("name", "prov").put("value", prov);
                stat.addObject().put("name", "act").put("value", act);
                stat.addObject().put("name", "susp").put("value", susp);
                sendFlight(ex, 200, "0:{\"a\":\"$@1\"}\n1:" + resp.toString() + "\n");
                return;
            }
            if ("00d4ec333776b70aa98c3f65601eae86ea02538ae1".equals(nextAction)) {
                long usedBytes = 0L;
                for (Profile p : profiles.values()) {
                    for (ObjectNode pack : p.packs) {
                        double iq = pack.path("iQuota").asDouble(0);
                        double rq = pack.path("rQuota").asDouble(iq);
                        if (iq > rq) {
                            usedBytes += Math.round((iq - rq) * 1048576.0);
                        }
                    }
                }
                ObjectNode resp = JSON.createObjectNode();
                resp.putObject("data").put("mth", usedBytes).put("day", usedBytes);
                sendFlight(ex, 200, "0:{\"a\":\"$@1\"}\n1:" + resp.toString() + "\n");
                return;
            }
            if ("0055308772db9b9a6a5fd7c8d8741d6b120195689a".equals(nextAction)) {
                ObjectNode resp = JSON.createObjectNode();
                resp.putObject("data").putObject("web").putObject("quos").put("dpkgUsg", 2 + customDataPackages.size());
                sendFlight(ex, 200, "0:{\"a\":\"$@1\"}\n1:" + resp.toString() + "\n");
                return;
            }
            sendFlight(ex, 404, "");
            return;
        }
        if ("/sim-data-usage".equals(path)) {
            long totalUsedMb = 0;
            long totalVoiceMin = 0;
            long totalSms = 0;
            for (Profile p : profiles.values()) {
                for (ObjectNode pack : p.packs) {
                    double iq = pack.path("iQuota").asDouble(0);
                    double rq = pack.path("rQuota").asDouble(iq);
                    if (iq > rq) {
                        totalUsedMb += Math.round(iq - rq);
                    }
                }
                if (p.status == 4) {
                    totalVoiceMin += 12;
                    totalSms += 5;
                }
            }
            ObjectNode resp = JSON.createObjectNode();
            resp.putObject("data")
                    .put("totalDataMb", totalUsedMb)
                    .put("monthlyDataMb", totalUsedMb)
                    .put("totalVoiceMinutes", totalVoiceMin)
                    .put("totalSmsCount", totalSms);
            sendFlight(ex, 200, "0:{\"a\":\"$@1\"}\n1:" + resp.toString() + "\n");
            return;
        }
        sendFlight(ex, 404, "");
    }

    private static void sendFlight(HttpExchange ex, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().add("Content-Type", "text/x-component; charset=utf-8");
        ex.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
        if (bytes.length > 0) {
            try (OutputStream out = ex.getResponseBody()) {
                out.write(bytes);
            }
        }
        ex.close();
    }

    static String error(int code, String field, String msg, String path) {
        ObjectNode e = JSON.createObjectNode();
        e.put("requestId", "6a150e23a896971e4e2f4e14");
        e.put("timestamp", 1774258044757L);
        e.putArray("errors").addObject().put("field", field).put("code", code).put("msg", msg);
        e.put("path", path);
        return e.toString();
    }

    private static void send(HttpExchange ex, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().add("Content-Type", "application/json");
        ex.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
        if (bytes.length > 0) {
            try (OutputStream out = ex.getResponseBody()) {
                out.write(bytes);
            }
        }
        ex.close();
    }

    private static void sleep(Duration d) {
        try {
            Thread.sleep(d);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static int closedPort() {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
