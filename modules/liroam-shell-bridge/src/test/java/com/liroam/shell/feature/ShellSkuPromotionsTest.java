package com.liroam.shell.feature;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;

import com.liroam.schema.testing.ItSchema;

/** 壳促销商品 {@code li_promotion_goods}：只认当前时刻在活动期内、未删除的行；没有该表时为空。 */
class ShellSkuPromotionsTest {

    private static JdbcClient jdbc;
    private static final Clock NOW = Clock.fixed(Instant.parse("2026-11-28T12:00:00Z"), ZoneOffset.UTC);

    @BeforeAll
    static void migrate() {
        jdbc = JdbcClient.create(ItSchema.migrated("shell_sku_promotions"));
        jdbc.sql("""
                CREATE TABLE li_promotion_goods (
                  id bigint NOT NULL PRIMARY KEY, delete_flag bit(1), start_time datetime(6), end_time datetime(6),
                  promotion_type varchar(255), sku_id varchar(255)) CHARACTER SET utf8mb3 COLLATE utf8mb3_general_ci""").update();
        // 壳按 Asia/Shanghai 存本地时刻：UTC 12:00 = 本地 20:00
        jdbc.sql("""
                INSERT INTO li_promotion_goods (id, delete_flag, start_time, end_time, promotion_type, sku_id) VALUES
                  (1, b'0', '2026-11-28 19:00:00', '2026-11-28 21:00:00', 'SECKILL', 's1'),
                  (2, b'0', '2026-11-28 10:00:00', '2026-11-28 23:00:00', 'FULL_DISCOUNT', 's1'),
                  (3, b'0', '2026-11-28 08:00:00', '2026-11-28 10:00:00', 'SECKILL', 's2'),
                  (4, b'1', '2026-11-28 19:00:00', '2026-11-28 21:00:00', 'SECKILL', 's3'),
                  (5, b'0', '2026-11-28 21:00:00', '2026-11-28 22:00:00', 'SECKILL', 's4')""").update();
    }

    @Test
    void returnsTypesActiveNowInShellLocalTime() {
        ShellSkuPromotions promotions = new ShellSkuPromotions(jdbc, NOW, java.time.ZoneId.of("Asia/Shanghai"));

        assertThat(promotions.activeTypes("s1")).containsExactlyInAnyOrder("SECKILL", "FULL_DISCOUNT");
        assertThat(promotions.activeTypes("s2")).as("已结束").isEmpty();
        assertThat(promotions.activeTypes("s3")).as("已删除").isEmpty();
        assertThat(promotions.activeTypes("s4")).as("未开始").isEmpty();
        assertThat(promotions.activeTypes("none")).isEmpty();
    }

    @Test
    void missingShellTableMeansNoPromotions() {
        JdbcClient bare = JdbcClient.create(ItSchema.migrated("shell_sku_promotions_bare"));
        assertThat(new ShellSkuPromotions(bare, NOW, java.time.ZoneId.of("Asia/Shanghai")).activeTypes("s1")).isEmpty();
    }
}
