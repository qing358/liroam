package com.liroam.shell.feature;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Set;

import org.springframework.jdbc.core.simple.JdbcClient;

import com.liroam.ops.feature.SkuPromotions;

/**
 * 功能开关按促销拦加购（如秒杀不改购物车类型）：读壳 {@code li_promotion_goods} 此刻在活动期内、未删除的行。壳按本地时区
 * {@code liroam.shell.zone} 存活动起止。库里没有该表（自有迁移的测试库）时为空。
 */
public class ShellSkuPromotions implements SkuPromotions {

    private final JdbcClient jdbc;
    private final Clock clock;
    private final ZoneId shellZone;

    public ShellSkuPromotions(JdbcClient jdbc, Clock clock, ZoneId shellZone) {
        this.jdbc = jdbc;
        this.clock = clock;
        this.shellZone = shellZone;
    }

    @Override
    public Set<String> activeTypes(String skuId) {
        boolean present = jdbc.sql("SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() AND table_name = 'li_promotion_goods'")
                .query(Integer.class).single() > 0;
        if (!present) {
            return Set.of();
        }
        LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), shellZone);
        return Set.copyOf(jdbc.sql("""
                SELECT DISTINCT promotion_type FROM li_promotion_goods
                 WHERE sku_id = ? AND (delete_flag IS NULL OR delete_flag = b'0') AND start_time <= ? AND end_time > ? AND promotion_type IS NOT NULL
                """).params(skuId, now, now).query(String.class).list());
    }
}
