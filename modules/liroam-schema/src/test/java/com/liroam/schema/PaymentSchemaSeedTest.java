package com.liroam.schema;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import com.liroam.schema.testing.ItSchema;

class PaymentSchemaSeedTest {

    private static JdbcTemplate jdbc;

    @BeforeAll
    static void migrate() {
        jdbc = new JdbcTemplate(ItSchema.migrated("payment_schema_seed"));
    }

    @Test
    void createsPaymentTablesAndDefaultDirectRoutes() {
        List<String> tables = jdbc.queryForList("""
                SELECT table_name FROM information_schema.tables
                 WHERE table_schema = DATABASE()
                   AND table_name IN ('lr_payment_channel_config', 'lr_payment_route', 'lr_payment_attempt', 'lr_payment_refund_attempt')
                 ORDER BY table_name
                """, String.class);
        assertThat(tables).containsExactly(
                "lr_payment_attempt",
                "lr_payment_channel_config",
                "lr_payment_refund_attempt",
                "lr_payment_route");

        List<String> enabledWechatMpMethods = jdbc.queryForList("""
                SELECT CONCAT(payment_method, '->', channel_code)
                  FROM lr_payment_route
                 WHERE terminal = 'WECHAT_MP' AND enabled = 1
                 ORDER BY sort_order, id
                """, String.class);
        assertThat(enabledWechatMpMethods).containsExactly("WECHAT->WECHAT_DIRECT", "WALLET->WALLET");

        List<String> enabledPcMethods = jdbc.queryForList("""
                SELECT CONCAT(payment_method, '->', channel_code)
                  FROM lr_payment_route
                 WHERE terminal = 'PC' AND enabled = 1
                 ORDER BY sort_order, id
                """, String.class);
        assertThat(enabledPcMethods).containsExactly("WECHAT->WECHAT_DIRECT", "ALIPAY->ALIPAY_DIRECT", "WALLET->WALLET");
    }

    @Test
    void registersChannelSecretCipherInSealedTables() {
        assertThat(SealedTables.ALL.stream().anyMatch(t -> "lr_payment_channel_config".equals(t.table())
                && t.columns().stream().anyMatch(c -> "secret_cipher".equals(c.column())))).isTrue();
    }
}
