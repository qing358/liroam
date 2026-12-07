package com.liroam.schema;

import static org.assertj.core.api.Assertions.assertThat;

import javax.sql.DataSource;

import org.flywaydb.core.api.output.MigrateResult;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import com.liroam.common.testing.ItDatabase;

class MigrationTest {

    @Test
    void migratesEmptyDatabaseAndSecondRunIsNoop() {
        DataSource ds = ItDatabase.fresh("schema_empty");
        int pending = pending(ds);

        MigrateResult first = LiroamMigrations.migrate(ds);
        MigrateResult second = LiroamMigrations.migrate(ds);

        assertThat(first.success).isTrue();
        assertThat(pending).isGreaterThanOrEqualTo(8);
        assertThat(first.migrationsExecuted).isEqualTo(pending);
        assertThat(second.migrationsExecuted).isZero();
        assertThat(new JdbcTemplate(ds).queryForObject(
                "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() AND table_name = 'lr_fulfillment_line'", Integer.class))
                .isEqualTo(1);
        assertThat(new JdbcTemplate(ds).queryForObject(
                "SELECT column_default FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'lr_notification' AND column_name = 'email_status'",
                String.class)).isEqualTo("NONE");
    }

    @Test
    void migratesShellDatabaseWithoutTouchingUpstreamTables() {
        DataSource ds = ItDatabase.fresh("schema_shell");
        JdbcTemplate jdbc = new JdbcTemplate(ds);
        jdbc.execute("CREATE TABLE li_order (id BIGINT PRIMARY KEY, sn VARCHAR(255)) CHARACTER SET utf8mb3 COLLATE utf8mb3_general_ci");
        jdbc.update("INSERT INTO li_order VALUES (1, 'O1')");
        jdbc.execute("CREATE TABLE li_member (id BIGINT PRIMARY KEY, username VARCHAR(255), mobile VARCHAR(255)) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci");
        int pending = pending(ds);

        MigrateResult result = LiroamMigrations.migrate(ds);

        assertThat(result.success).isTrue();
        assertThat(result.migrationsExecuted).isEqualTo(pending);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM lr_flyway_schema_history WHERE type = 'BASELINE'", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT sn FROM li_order WHERE id = 1", String.class)).isEqualTo("O1");
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'li_order'", Integer.class))
                .isEqualTo(2);
        assertThat(jdbc.queryForObject(
                "SELECT column_type FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'li_member' AND column_name = 'email'",
                String.class)).isEqualTo("varchar(128)");
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM information_schema.statistics WHERE table_schema = DATABASE() AND table_name = 'li_member' AND index_name = 'uk_li_member_email' AND non_unique = 0",
                Integer.class)).isEqualTo(1);
    }

    @Test
    void cleansLegacyDemoStoreNamesInShellTables() {
        DataSource ds = ItDatabase.fresh("schema_store_clean");
        JdbcTemplate jdbc = new JdbcTemplate(ds);
        jdbc.execute("CREATE TABLE li_store (id BIGINT PRIMARY KEY, store_name VARCHAR(255), store_desc VARCHAR(255)) CHARACTER SET utf8mb4");
        jdbc.execute("CREATE TABLE li_store_detail (id BIGINT PRIMARY KEY, store_id VARCHAR(64), store_name VARCHAR(255)) CHARACTER SET utf8mb4");
        jdbc.execute("CREATE TABLE li_goods (id BIGINT PRIMARY KEY, store_name VARCHAR(255), brand_id VARCHAR(64), intro TEXT) CHARACTER SET utf8mb4");
        jdbc.execute("CREATE TABLE li_goods_sku (id BIGINT PRIMARY KEY, store_name VARCHAR(255), brand_id VARCHAR(64), intro TEXT) CHARACTER SET utf8mb4");
        jdbc.execute("CREATE TABLE li_order (id BIGINT PRIMARY KEY, sn VARCHAR(64), store_name VARCHAR(255)) CHARACTER SET utf8mb4");
        jdbc.execute("CREATE TABLE li_member (id BIGINT PRIMARY KEY, username VARCHAR(64), mobile VARCHAR(64), nick_name VARCHAR(255)) CHARACTER SET utf8mb4");

        jdbc.update("INSERT INTO li_store VALUES (9100000000000002002, '演示自营店', '本机演示店铺')");
        jdbc.update("INSERT INTO li_store_detail VALUES (9100000000000002003, '9100000000000002002', '演示自营店')");
        jdbc.update("INSERT INTO li_goods VALUES (1, '演示自营店', '0', 'test')");
        jdbc.update("INSERT INTO li_goods_sku VALUES (2, '演示自营店', '0', 'test')");
        jdbc.update("INSERT INTO li_order VALUES (3, 'O1', '演示自营店')");
        jdbc.update("INSERT INTO li_member VALUES (9100000000000002001, 'liroam_demo_seller', '13900000009', '演示店主')");

        MigrateResult result = LiroamMigrations.migrate(ds);

        assertThat(result.success).isTrue();
        assertThat(jdbc.queryForObject("SELECT store_name FROM li_store WHERE id = 9100000000000002002", String.class)).isEqualTo("轻游官方自营店");
        assertThat(jdbc.queryForObject("SELECT store_desc FROM li_store WHERE id = 9100000000000002002", String.class)).isEqualTo("轻游 Liroam 官方自营店铺");
        assertThat(jdbc.queryForObject("SELECT store_name FROM li_store_detail WHERE id = 9100000000000002003", String.class)).isEqualTo("轻游官方自营店");
        assertThat(jdbc.queryForObject("SELECT store_name FROM li_goods WHERE id = 1", String.class)).isEqualTo("轻游官方自营店");
        assertThat(jdbc.queryForObject("SELECT store_name FROM li_goods_sku WHERE id = 2", String.class)).isEqualTo("轻游官方自营店");
        assertThat(jdbc.queryForObject("SELECT store_name FROM li_order WHERE id = 3", String.class)).isEqualTo("轻游官方自营店");
        assertThat(jdbc.queryForObject("SELECT nick_name FROM li_member WHERE id = 9100000000000002001", String.class)).isEqualTo("轻游自营店长");
    }

    @Test
    void unescapesHtmlEntityPlusSignInCatalogAndShellGoodsTables() {
        DataSource ds = ItDatabase.fresh("schema_unescape_plus");
        JdbcTemplate jdbc = new JdbcTemplate(ds);
        jdbc.execute("""
                CREATE TABLE li_goods (
                    id BIGINT PRIMARY KEY,
                    brand_id VARCHAR(64),
                    goods_name VARCHAR(255),
                    selling_point VARCHAR(255),
                    intro TEXT,
                    mobile_intro TEXT
                ) CHARACTER SET utf8mb4
                """);
        jdbc.execute("""
                CREATE TABLE li_goods_sku (
                    id BIGINT PRIMARY KEY,
                    brand_id VARCHAR(64),
                    goods_name VARCHAR(255),
                    simple_specs VARCHAR(255),
                    specs TEXT,
                    selling_point VARCHAR(255),
                    intro TEXT,
                    mobile_intro TEXT
                ) CHARACTER SET utf8mb4
                """);
        jdbc.execute("CREATE TABLE li_order_item (id BIGINT PRIMARY KEY, goods_name VARCHAR(255), specs VARCHAR(255)) CHARACTER SET utf8mb4");

        jdbc.update("INSERT INTO li_goods VALUES (10, '0', '日本 7 天 5GB &#43; 100 分钟', '高速 5G &#43; 通话', '支持 4G&#43;5G', '支持 4G&#43;5G')");
        jdbc.update("INSERT INTO li_goods_sku VALUES (20, '0', '日本 7 天 5GB &#43; 100 分钟', '7 天 5GB &#43; 100 分钟 &#43; 50 条', '{\"套餐\":\"7 天 5GB &#43; 100 分钟 &#43; 50 条\"}', '高速 &#43; 稳定', '说明&#43;1', '说明&#43;2')");
        jdbc.update("INSERT INTO li_order_item VALUES (30, '日本 7 天 5GB &#43; 100 分钟', '7 天 5GB &#43; 100 分钟 &#43; 50 条')");

        MigrateResult result = LiroamMigrations.migrate(ds);
        assertThat(result.success).isTrue();
        assertThat(jdbc.queryForObject("SELECT goods_name FROM li_goods WHERE id = 10", String.class)).isEqualTo("日本 7 天 5GB + 100 分钟");
        assertThat(jdbc.queryForObject("SELECT selling_point FROM li_goods WHERE id = 10", String.class)).isEqualTo("高速 5G + 通话");
        assertThat(jdbc.queryForObject("SELECT simple_specs FROM li_goods_sku WHERE id = 20", String.class)).isEqualTo("7 天 5GB + 100 分钟 + 50 条");
        assertThat(jdbc.queryForObject("SELECT specs FROM li_goods_sku WHERE id = 20", String.class)).isEqualTo("{\"套餐\":\"7 天 5GB + 100 分钟 + 50 条\"}");
        assertThat(jdbc.queryForObject("SELECT specs FROM li_order_item WHERE id = 30", String.class)).isEqualTo("7 天 5GB + 100 分钟 + 50 条");
        assertThat(jdbc.queryForObject("SELECT display_name FROM lr_payment_channel_config WHERE channel_code = 'MOCK'", String.class))
                .isEqualTo("沙箱联调通道");
    }

    /** 各阶段都会加迁移，按目录里的待执行数断言，不写死个数。 */
    private static int pending(DataSource ds) {
        return LiroamMigrations.flyway(ds).info().pending().length;
    }
}
