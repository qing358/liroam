package com.liroam.refund;

import java.time.Duration;

import com.liroam.common.setting.SettingKey;

/** 退款相关运营配置（domain-design §13）；这里是唯一注册处。 */
public final class RefundSettings {

    private RefundSettings() {
    }

    public static final SettingKey<Boolean> AUTO_REVIEW = SettingKey.global("refund.auto_review", Boolean.class, false,
            "开启后，规则建议自动通过的退款申请即自动批准并执行卡动作；关闭时建议只供后台参考");

    public static final SettingKey<Duration> ALERT_PENDING_AGE = SettingKey.global("refund.alert_pending_age", Duration.class, Duration.ofHours(24),
            "原路退款提交后超过此时长仍未到账即告警");
}
