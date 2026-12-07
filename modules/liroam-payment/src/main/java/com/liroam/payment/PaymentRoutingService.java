package com.liroam.payment;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionOperations;

import com.liroam.common.audit.AuditLog;
import com.liroam.common.safety.ProductionProfiles;
import com.liroam.common.time.UtcColumns;
import com.liroam.common.web.UserFacingException;
import com.liroam.payment.PaymentChannelAdapter.ChannelReadiness;
import com.liroam.payment.PaymentChannelAdapter.ChannelRuntimeConfig;
import com.liroam.payment.PaymentChannelAdapter.ProbeResult;

import tools.jackson.databind.json.JsonMapper;

public class PaymentRoutingService {

    private static final Logger log = LoggerFactory.getLogger(PaymentRoutingService.class);

    /** 微信小程序端合规禁用的支付方式（微信平台审核与运行期红线）。 */
    private static final Set<PaymentMethod> FORBIDDEN_ON_WECHAT_MP = EnumSet.of(PaymentMethod.ALIPAY, PaymentMethod.UNIONPAY);

    public record AvailableMethodView(
            String method,
            String label,
            int sortOrder) {
    }

    public record RouteCellView(
            String terminal,
            String terminalLabel,
            String paymentMethod,
            String paymentMethodLabel,
            String channelCode,
            String channelDisplayName,
            boolean enabled,
            int sortOrder,
            boolean forbiddenOnTerminal) {
    }

    public record RouteUpdateItem(
            String terminal,
            String paymentMethod,
            String channelCode,
            boolean enabled,
            Integer sortOrder) {
    }

    public record ResolvedRoute(
            PaymentTerminal terminal,
            PaymentMethod paymentMethod,
            PaymentChannelAdapter adapter,
            ChannelRuntimeConfig runtimeConfig) {
    }

    private record RouteRow(
            String terminal,
            String paymentMethod,
            String channelCode,
            boolean enabled,
            int sortOrder) {
    }

    private final JdbcClient jdbc;
    private final TransactionOperations tx;
    private final PaymentChannelRegistry registry;
    private final PaymentChannelStore channelStore;
    private final AuditLog audit;
    private final Environment env;
    private final Clock clock;
    private final JsonMapper json = JsonMapper.shared();

    public PaymentRoutingService(
            JdbcClient jdbc,
            TransactionOperations tx,
            PaymentChannelRegistry registry,
            PaymentChannelStore channelStore,
            AuditLog audit,
            Environment env,
            Clock clock) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.registry = registry;
        this.channelStore = channelStore;
        this.audit = audit;
        this.env = env;
        this.clock = clock;
    }

    public static boolean isForbidden(PaymentTerminal terminal, PaymentMethod method) {
        return terminal == PaymentTerminal.WECHAT_MP && FORBIDDEN_ON_WECHAT_MP.contains(method);
    }

    public List<AvailableMethodView> availableMethods(PaymentTerminal terminal, boolean walletFeatureEnabled) {
        List<RouteRow> rows = jdbc.sql("""
                SELECT terminal, payment_method, channel_code, enabled, sort_order
                  FROM lr_payment_route
                 WHERE terminal = ? AND enabled = 1
                 ORDER BY sort_order ASC, id ASC
                """)
                .param(terminal.name())
                .query((rs, i) -> new RouteRow(
                        rs.getString("terminal"),
                        rs.getString("payment_method"),
                        rs.getString("channel_code"),
                        rs.getInt("enabled") != 0,
                        rs.getInt("sort_order")))
                .list();

        List<AvailableMethodView> views = new ArrayList<>();
        for (RouteRow row : rows) {
            PaymentMethod method = PaymentMethod.parse(row.paymentMethod()).orElse(null);
            if (method == null) {
                continue;
            }
            if (isForbidden(terminal, method)) {
                continue;
            }
            if (method == PaymentMethod.WALLET && !walletFeatureEnabled) {
                continue;
            }
            var adapterOpt = registry.find(row.channelCode());
            if (adapterOpt.isEmpty()) {
                continue;
            }
            PaymentChannelAdapter adapter = adapterOpt.get();
            if (!adapter.supportedMethods().contains(method) || !adapter.supportedTerminals().contains(terminal)) {
                continue;
            }
            ChannelRuntimeConfig cfg = channelStore.runtimeConfig(adapter.channelCode());
            if (!cfg.enabled()) {
                continue;
            }
            if (!adapter.checkTerminalReadiness(terminal, method, cfg).ready()) {
                continue;
            }
            views.add(new AvailableMethodView(method.name(), method.label(), row.sortOrder()));
        }
        return views;
    }

    public ResolvedRoute resolveRoute(PaymentTerminal terminal, PaymentMethod method, boolean walletFeatureEnabled) {
        if (isForbidden(terminal, method)) {
            throw new UserFacingException("微信小程序端不支持" + method.label());
        }
        if (method == PaymentMethod.WALLET && !walletFeatureEnabled) {
            throw new UserFacingException("余额支付已关闭");
        }
        RouteRow row = jdbc.sql("""
                SELECT terminal, payment_method, channel_code, enabled, sort_order
                  FROM lr_payment_route
                 WHERE terminal = ? AND payment_method = ?
                """)
                .params(terminal.name(), method.name())
                .query((rs, i) -> new RouteRow(
                        rs.getString("terminal"),
                        rs.getString("payment_method"),
                        rs.getString("channel_code"),
                        rs.getInt("enabled") != 0,
                        rs.getInt("sort_order")))
                .optional()
                .filter(RouteRow::enabled)
                .orElseThrow(() -> {
                    log.warn("收银路由未启用：terminal={}, method={}", terminal, method);
                    return new UserFacingException("当前终端未启用" + method.label());
                });

        PaymentChannelAdapter adapter = registry.require(row.channelCode());
        if (ProductionProfiles.isProduction(env) && (adapter.isSimulated() || BuiltInChannels.MOCK.equalsIgnoreCase(adapter.channelCode()))) {
            log.error("生产环境拦截模拟收单路由：terminal={}, method={}, channel={}", terminal, method, adapter.channelCode());
            throw new UserFacingException("生产环境禁止使用模拟支付通道");
        }
        ChannelRuntimeConfig cfg = channelStore.runtimeConfig(adapter.channelCode());
        if (!cfg.enabled()) {
            log.warn("收银路由目标通道已停用：terminal={}, method={}, channel={}", terminal, method, adapter.channelCode());
            throw new UserFacingException("支付收单通道已停用：" + adapter.displayName());
        }
        ChannelReadiness readiness = adapter.checkTerminalReadiness(terminal, method, cfg);
        if (!readiness.ready()) {
            log.warn("收银路由目标通道未就绪：terminal={}, method={}, channel={}, reason={}",
                    terminal, method, adapter.channelCode(), readiness.message());
            throw new UserFacingException("支付收单通道配置未就绪：" + readiness.message());
        }
        return new ResolvedRoute(terminal, method, adapter, cfg);
    }

    public List<RouteCellView> listRouteMatrix() {
        Map<String, RouteRow> dbMap = new LinkedHashMap<>();
        jdbc.sql("SELECT terminal, payment_method, channel_code, enabled, sort_order FROM lr_payment_route")
                .query((rs, i) -> new RouteRow(
                        rs.getString("terminal"),
                        rs.getString("payment_method"),
                        rs.getString("channel_code"),
                        rs.getInt("enabled") != 0,
                        rs.getInt("sort_order")))
                .list()
                .forEach(r -> dbMap.put(r.terminal() + ":" + r.paymentMethod(), r));

        List<RouteCellView> cells = new ArrayList<>();
        for (PaymentTerminal terminal : PaymentTerminal.values()) {
            int defaultSort = 10;
            for (PaymentMethod method : PaymentMethod.values()) {
                boolean forbidden = isForbidden(terminal, method);
                RouteRow existing = dbMap.get(terminal.name() + ":" + method.name());
                String channelCode = existing != null ? existing.channelCode() : defaultChannelFor(method);
                boolean enabled = !forbidden && existing != null && existing.enabled();
                int sortOrder = existing != null ? existing.sortOrder() : defaultSort;
                String displayName = registry.find(channelCode).map(PaymentChannelAdapter::displayName).orElse(channelCode);
                cells.add(new RouteCellView(
                        terminal.name(),
                        terminal.label(),
                        method.name(),
                        method.label(),
                        channelCode,
                        displayName,
                        enabled,
                        sortOrder,
                        forbidden));
                defaultSort += 10;
            }
        }
        cells.sort(Comparator.comparing((RouteCellView c) -> PaymentTerminal.valueOf(c.terminal()).ordinal())
                .thenComparingInt(RouteCellView::sortOrder)
                .thenComparing(c -> PaymentMethod.valueOf(c.paymentMethod()).ordinal()));
        return cells;
    }

    public List<RouteCellView> saveRoutes(List<RouteUpdateItem> items, String actor) {
        if (items == null || items.isEmpty()) {
            throw new UserFacingException("路由配置项不能为空");
        }
        boolean prod = ProductionProfiles.isProduction(env);

        for (RouteUpdateItem item : items) {
            PaymentTerminal terminal = parseTerminalStrict(item.terminal());
            PaymentMethod method = PaymentMethod.parse(item.paymentMethod())
                    .orElseThrow(() -> new UserFacingException("不认识的支付方式：" + item.paymentMethod()));
            String code = PaymentChannelRegistry.normalize(item.channelCode());

            if (isForbidden(terminal, method) && item.enabled()) {
                throw new UserFacingException("微信小程序端合规禁止启用" + method.label());
            }
            PaymentChannelAdapter adapter = registry.require(code);
            if (prod && (adapter.isSimulated() || BuiltInChannels.MOCK.equals(code)) && item.enabled()) {
                throw new UserFacingException("生产环境禁止将支付路由切换到模拟通道（MOCK）");
            }
            if (item.enabled()) {
                if (!adapter.supportedMethods().contains(method)) {
                    throw new UserFacingException("通道 " + adapter.displayName() + " 不支持" + method.label());
                }
                if (!adapter.supportedTerminals().contains(terminal)) {
                    throw new UserFacingException("通道 " + adapter.displayName() + " 不支持终端" + terminal.label());
                }
                ChannelRuntimeConfig runtime = channelStore.runtimeConfig(code);
                if (!runtime.enabled()) {
                    throw new UserFacingException("通道 " + adapter.displayName() + " 处于停用状态，请先启用通道");
                }
                ChannelReadiness readiness = adapter.checkTerminalReadiness(terminal, method, runtime);
                if (!readiness.ready()) {
                    throw new UserFacingException("通道 " + adapter.displayName() + " 未就绪，禁止切流：" + readiness.message());
                }
            }
        }

        String beforeJson = toJson(listRouteMatrix());
        LocalDateTime now = UtcColumns.toColumn(clock.instant());
        tx.executeWithoutResult(status -> {
            for (RouteUpdateItem item : items) {
                PaymentTerminal terminal = parseTerminalStrict(item.terminal());
                PaymentMethod method = PaymentMethod.parse(item.paymentMethod()).orElseThrow();
                String code = PaymentChannelRegistry.normalize(item.channelCode());
                boolean enabled = !isForbidden(terminal, method) && item.enabled();
                int sortOrder = item.sortOrder() != null ? item.sortOrder() : defaultSortFor(method);

                jdbc.sql("""
                        INSERT INTO lr_payment_route (terminal, payment_method, channel_code, enabled, sort_order, updated_by, created_at, updated_at)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                        ON DUPLICATE KEY UPDATE
                            channel_code = VALUES(channel_code),
                            enabled = VALUES(enabled),
                            sort_order = VALUES(sort_order),
                            updated_by = VALUES(updated_by),
                            updated_at = VALUES(updated_at)
                        """)
                        .params(terminal.name(), method.name(), code, enabled ? 1 : 0, sortOrder, actor, now, now)
                        .update();
            }
            String afterJson = toJson(listRouteMatrix());
            audit.record(actor == null ? "system" : actor, "PAYMENT_ROUTE_SWITCH", "PAYMENT_ROUTE", "MATRIX", beforeJson, afterJson);
        });

        return listRouteMatrix();
    }

    public ProbeResult probeChannel(String channelCode, String actor) {
        String code = PaymentChannelRegistry.normalize(channelCode);
        PaymentChannelAdapter adapter = registry.require(code);
        ChannelRuntimeConfig runtime = channelStore.runtimeConfig(code);
        ProbeResult probeResult = adapter.probe(runtime);
        channelStore.recordProbeResult(code, probeResult, actor);
        audit.record(actor == null ? "system" : actor, "PAYMENT_CHANNEL_PROBE", "PAYMENT_CHANNEL", code, null, toJson(probeResult));
        return probeResult;
    }

    private static PaymentTerminal parseTerminalStrict(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new UserFacingException("终端类型不能为空");
        }
        try {
            return PaymentTerminal.valueOf(raw.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new UserFacingException("不认识的终端类型：" + raw);
        }
    }

    private static String defaultChannelFor(PaymentMethod method) {
        return switch (method) {
            case WECHAT -> BuiltInChannels.WECHAT_DIRECT;
            case ALIPAY -> BuiltInChannels.ALIPAY_DIRECT;
            case WALLET -> BuiltInChannels.WALLET;
            case UNIONPAY -> BuiltInChannels.WECHAT_DIRECT;
        };
    }

    private static int defaultSortFor(PaymentMethod method) {
        return switch (method) {
            case WECHAT -> 10;
            case ALIPAY -> 20;
            case UNIONPAY -> 30;
            case WALLET -> 40;
        };
    }

    private String toJson(Object obj) {
        try {
            return json.writeValueAsString(obj);
        } catch (RuntimeException e) {
            throw new IllegalStateException("序列化路由快照失败", e);
        }
    }
}
