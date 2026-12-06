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

    /** 各阶段都会加迁移，按目录里的待执行数断言，不写死个数。 */
    private static int pending(DataSource ds) {
        return LiroamMigrations.flyway(ds).info().pending().length;
    }
}
