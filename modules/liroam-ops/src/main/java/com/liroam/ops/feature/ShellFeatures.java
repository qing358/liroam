package com.liroam.ops.feature;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

import com.liroam.common.audit.AuditLog;
import com.liroam.common.web.UserFacingException;

/**
 * 底座功能开关（集成方案 §4、计划 K1）。开关与绑定在 {@code lr_shell_feature} / {@code lr_shell_feature_binding}（种子 {@code R__liroam_shell_features}）；
 * 关闭的开关：管理端 / 商家端菜单经 {@link MenuParking} 停放，老买家端路由由前端读 {@link #closed()} 隐藏，buyer API 前缀由过滤器按
 * {@link #blocksBuyer} 拒绝（含交易购物车接口上已关的购物车类型与秒杀等促销 SKU）。
 */
public class ShellFeatures {

    public static final String MANAGER_MENU = "MANAGER_MENU";
    public static final String STORE_MENU = "STORE_MENU";
    public static final String BUYER_ROUTE = "BUYER_ROUTE";
    public static final String BUYER_API = "BUYER_API";
    public static final String BUYER_CART_TYPE = "BUYER_CART_TYPE";
    public static final String BUYER_PROMOTION = "BUYER_PROMOTION";

    /** 壳交易购物车接口（加购 / 立即购买 / 结算 / 下单）；其下按购物车类型拦，根路径本身是加购。 */
    public static final String CART_PATH = "/buyer/trade/carts";

    public record Bindings(int managerMenus, int storeMenus, int buyerRoutes, int buyerApis, int buyerOrderTypes) {
    }

    /** 一次买家请求里与开关有关的部分：路径、壳购物车类型（{@code cartType} / {@code way}）、加购的 SKU。 */
    public record BuyerRequest(String path, String cartType, String skuId) {

        public static BuyerRequest of(String path) {
            return new BuyerRequest(path, null, null);
        }
    }

    public record Feature(String featureKey, String title, boolean enabled, String note, Bindings bindings) {
    }

    /** 买家端可读：已关闭的开关与它们管到的老买家端路由名。 */
    public record BuyerView(List<String> featureKeys, List<String> buyerRoutes) {
    }

    private record Closed(List<String> apiPrefixes, Set<String> cartTypes, Set<String> promotionTypes, Instant loadedAt) {
    }

    private final JdbcClient jdbc;
    private final TransactionTemplate tx;
    private final AuditLog audit;
    private final Optional<MenuParking> parking;
    private final Optional<SkuPromotions> promotions;
    private final Clock clock;
    private final Duration apiCacheTtl;
    private volatile Closed closedCache;

    public ShellFeatures(JdbcClient jdbc, TransactionTemplate tx, AuditLog audit, Optional<MenuParking> parking, Optional<SkuPromotions> promotions,
            Clock clock, Duration apiCacheTtl) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.audit = audit;
        this.parking = parking;
        this.promotions = promotions;
        this.clock = clock;
        this.apiCacheTtl = apiCacheTtl;
    }

    public List<Feature> list() {
        return jdbc.sql("""
                SELECT f.feature_key, f.title, f.enabled, f.note,
                       SUM(b.kind = 'MANAGER_MENU') mm, SUM(b.kind = 'STORE_MENU') sm, SUM(b.kind = 'BUYER_ROUTE') br, SUM(b.kind = 'BUYER_API') ba,
                       SUM(b.kind IN ('BUYER_CART_TYPE', 'BUYER_PROMOTION')) bo
                  FROM lr_shell_feature f LEFT JOIN lr_shell_feature_binding b ON b.feature_key = f.feature_key
                 GROUP BY f.id, f.feature_key, f.title, f.enabled, f.note, f.sort_order
                 ORDER BY f.sort_order, f.feature_key
                """).query((rs, i) -> new Feature(rs.getString("feature_key"), rs.getString("title"), rs.getBoolean("enabled"), rs.getString("note"),
                new Bindings(rs.getInt("mm"), rs.getInt("sm"), rs.getInt("br"), rs.getInt("ba"), rs.getInt("bo")))).list();
    }

    public BuyerView closed() {
        List<String> keys = jdbc.sql("SELECT feature_key FROM lr_shell_feature WHERE enabled = 0 ORDER BY sort_order, feature_key")
                .query(String.class).list();
        return new BuyerView(keys, closedRefs(BUYER_ROUTE));
    }

    /** 切换开关：留审计（无变化不留），并立即同步菜单停放（无变化也同步一次，修复漂移）。 */
    public Feature setEnabled(String featureKey, boolean enabled, String operator) {
        if (operator == null || !operator.startsWith("manager:")) {
            throw new UserFacingException("只有平台管理员可以切换功能开关");
        }
        tx.executeWithoutResult(status -> {
            Boolean before = jdbc.sql("SELECT enabled FROM lr_shell_feature WHERE feature_key = ? FOR UPDATE").param(featureKey)
                    .query(Boolean.class).optional().orElseThrow(() -> new UserFacingException("没有这个功能开关"));
            if (before != enabled) {
                jdbc.sql("UPDATE lr_shell_feature SET enabled = ?, updated_at = UTC_TIMESTAMP(3) WHERE feature_key = ?").params(enabled, featureKey)
                        .update();
                audit.record(operator, "SHELL_FEATURE_SWITCH", "SHELL_FEATURE", featureKey, "{\"enabled\":" + before + "}",
                        "{\"enabled\":" + enabled + "}");
            }
            syncMenus();
        });
        closedCache = null;
        return list().stream().filter(f -> f.featureKey().equals(featureKey)).findFirst().orElseThrow();
    }

    /** 按当前开关状态同步两端菜单停放；返回各菜单表的停放行数（没有壳菜单端口时为空）。 */
    public Map<MenuParking.Menu, Integer> sync() {
        return tx.execute(status -> syncMenus());
    }

    /**
     * buyer API 拦截的唯一判定：已关的路径前缀（按路径段匹配）；交易购物车接口上已关的购物车类型（拼团、积分、砍价）；
     * 加购 / 立即购买的 SKU 此刻有已关的促销（秒杀不改购物车类型）。开关读短缓存 {@code apiCacheTtl}。
     */
    public boolean blocksBuyer(BuyerRequest request) {
        Closed closed = closedNow();
        String path = request.path();
        if (closed.apiPrefixes().stream().anyMatch(p -> path.equals(p) || path.startsWith(p.endsWith("/") ? p : p + "/"))) {
            return true;
        }
        if (!path.equals(CART_PATH) && !path.startsWith(CART_PATH + "/")) {
            return false;
        }
        if (request.cartType() != null && closed.cartTypes().contains(request.cartType().trim().toUpperCase(Locale.ROOT))) {
            return true;
        }
        if (!path.equals(CART_PATH) || request.skuId() == null || closed.promotionTypes().isEmpty() || promotions.isEmpty()) {
            return false;
        }
        return promotions.get().activeTypes(request.skuId()).stream().anyMatch(closed.promotionTypes()::contains);
    }

    private Closed closedNow() {
        Closed current = closedCache;
        Instant now = clock.instant();
        if (current == null || !now.isBefore(current.loadedAt().plus(apiCacheTtl))) {
            current = new Closed(closedRefs(BUYER_API), Set.copyOf(closedRefs(BUYER_CART_TYPE)), Set.copyOf(closedRefs(BUYER_PROMOTION)), now);
            closedCache = current;
        }
        return current;
    }

    private Map<MenuParking.Menu, Integer> syncMenus() {
        Map<MenuParking.Menu, Integer> parked = new EnumMap<>(MenuParking.Menu.class);
        parking.ifPresent(port -> {
            for (MenuParking.Menu menu : MenuParking.Menu.values()) {
                parked.put(menu, port.sync(menu, new HashSet<>(closedRefs(menu.name()))));
            }
        });
        return parked;
    }

    private List<String> closedRefs(String kind) {
        return jdbc.sql("""
                SELECT b.ref FROM lr_shell_feature_binding b JOIN lr_shell_feature f ON f.feature_key = b.feature_key
                 WHERE f.enabled = 0 AND b.kind = ? ORDER BY b.ref
                """).param(kind).query(String.class).list();
    }
}
