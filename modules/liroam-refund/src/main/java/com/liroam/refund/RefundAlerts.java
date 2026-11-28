package com.liroam.refund;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import org.springframework.jdbc.core.simple.JdbcClient;

import com.liroam.common.ops.OpsAlert;
import com.liroam.common.ops.OpsAlert.Level;
import com.liroam.common.ops.OpsAlertSource;
import com.liroam.common.setting.Settings;
import com.liroam.common.time.UtcColumns;

/** 退款侧告警：原路退款已转人工、退款中迟迟不到账。阈值见 {@link RefundSettings}。 */
public class RefundAlerts implements OpsAlertSource {

    private final JdbcClient jdbc;
    private final Settings settings;

    public RefundAlerts(JdbcClient jdbc, Settings settings) {
        this.jdbc = jdbc;
        this.settings = settings;
    }

    @Override
    public List<OpsAlert> check(Instant now) {
        List<OpsAlert> alerts = new ArrayList<>();
        long failed = count("SELECT COUNT(*) FROM lr_refund_case WHERE status = 'REFUNDING' AND refund_error IS NOT NULL");
        if (failed > 0) {
            alerts.add(new OpsAlert("REFUND_FAILED", Level.CRITICAL, "原路退款失败待人工", "到退款页核对支付平台后重试，或手工退款后确认已退", failed));
        }
        Duration age = settings.get(RefundSettings.ALERT_PENDING_AGE);
        long stale = count("SELECT COUNT(*) FROM lr_refund_case WHERE status = 'REFUNDING' AND refund_error IS NULL AND refund_requested_at < ?",
                UtcColumns.toColumn(now.minus(age)));
        if (stale > 0) {
            alerts.add(new OpsAlert("REFUND_PENDING_STALE", Level.WARN, "原路退款迟迟未到账", "提交超过 " + age.toHours() + " 小时仍在等支付渠道回调", stale));
        }
        return alerts;
    }

    private long count(String sql, Object... args) {
        return jdbc.sql(sql).params(args).query(Long.class).single();
    }
}
