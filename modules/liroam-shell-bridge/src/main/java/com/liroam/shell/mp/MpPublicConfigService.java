package com.liroam.shell.mp;

import java.util.List;
import java.util.Objects;

import org.springframework.core.env.Environment;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;

import com.liroam.common.setting.SettingKey;
import com.liroam.common.setting.SettingScope;
import com.liroam.common.setting.Settings;
import com.liroam.payment.PaymentChannelStore;
import com.liroam.payment.PaymentChannelStore.ChannelConfigView;

/**
 * 微信小程序公开配置（品牌名、半屏收银小程序 AppID、客服时间、客服电话、协议文章引用）。
 *
 * <p>客服时间与客服电话按「运营库 {@code lr_setting} -> 环境变量 -> 空串」回落，绝不硬编码编造号码或时间。
 */
public class MpPublicConfigService {

    public static final SettingKey<String> BRAND_NAME = SettingKey.global("brand.name", String.class, "轻游",
            "品牌展示名称");
    public static final SettingKey<String> SUPPORT_HOURS = SettingKey.global("support.hours", String.class, "",
            "客服在线服务时间");
    public static final SettingKey<String> SUPPORT_PHONE = SettingKey.global("support.phone", String.class, "",
            "客服联系电话");

    public static final String DEFAULT_BRAND_NAME = "轻游";
    public static final String DEFAULT_EMBEDDED_MP_APP_ID = "wx889424d565967811";
    public static final String USER_AGREEMENT_TYPE = "USER_AGREEMENT";
    public static final String PRIVACY_POLICY_TYPE = "PRIVACY_POLICY";

    private final Settings settings;
    private final Environment env;
    private final JdbcClient jdbc;
    private final PaymentChannelStore channelStore;

    public record PublicConfig(
            String brandName,
            String embeddedMpAppId,
            String supportHours,
            String supportPhone,
            String userAgreementArticleType,
            String privacyPolicyArticleType,
            String userAgreementArticleId,
            String privacyPolicyArticleId) {
    }

    public MpPublicConfigService(Settings settings, Environment env, JdbcClient jdbc) {
        this(settings, env, jdbc, null);
    }

    public MpPublicConfigService(Settings settings, Environment env, JdbcClient jdbc,
            PaymentChannelStore channelStore) {
        this.settings = Objects.requireNonNull(settings, "settings");
        this.env = Objects.requireNonNull(env, "env");
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
        this.channelStore = channelStore;
    }

    public PublicConfig read() {
        String brandName = firstNonBlank(
                settings.get(BRAND_NAME, SettingScope.GLOBAL),
                env.getProperty("liroam.brand.name"),
                DEFAULT_BRAND_NAME);

        String embeddedMpAppId = firstNonBlank(
                resolveChannelEmbeddedAppId(),
                env.getProperty("liroam.mp.embedded-app-id"),
                DEFAULT_EMBEDDED_MP_APP_ID);

        String hours = firstNonBlank(
                settings.get(SUPPORT_HOURS, SettingScope.GLOBAL),
                env.getProperty("liroam.mp.support-hours"),
                env.getProperty("LIROAM_SUPPORT_HOURS"),
                env.getProperty("NUXT_PUBLIC_SUPPORT_HOURS"));

        String phone = firstNonBlank(
                settings.get(SUPPORT_PHONE, SettingScope.GLOBAL),
                env.getProperty("liroam.mp.support-phone"),
                env.getProperty("LIROAM_SUPPORT_PHONE"),
                env.getProperty("NUXT_PUBLIC_SUPPORT_PHONE"));

        String userAgreementId = queryPublishedArticleId(USER_AGREEMENT_TYPE);
        String privacyPolicyId = queryPublishedArticleId(PRIVACY_POLICY_TYPE);

        return new PublicConfig(
                brandName,
                embeddedMpAppId,
                hours,
                phone,
                USER_AGREEMENT_TYPE,
                PRIVACY_POLICY_TYPE,
                userAgreementId,
                privacyPolicyId);
    }

    private String resolveChannelEmbeddedAppId() {
        if (channelStore == null) {
            return "";
        }
        try {
            for (ChannelConfigView view : channelStore.listViews()) {
                if (view.enabled() && view.config() != null) {
                    String candidate = view.config().get("embeddedMpAppId");
                    if (candidate != null && !candidate.trim().isEmpty()) {
                        return candidate.trim();
                    }
                }
            }
            for (ChannelConfigView view : channelStore.listViews()) {
                if (view.config() != null) {
                    String candidate = view.config().get("embeddedMpAppId");
                    if (candidate != null && !candidate.trim().isEmpty()) {
                        return candidate.trim();
                    }
                }
            }
        } catch (RuntimeException ignored) {
            // 通道表尚未就绪或独立单测未装配通道存储时回退环境与默认配置
        }
        return "";
    }

    private String queryPublishedArticleId(String articleType) {
        try {
            List<String> rows = jdbc.sql("""
                    SELECT CAST(id AS CHAR) FROM li_article
                    WHERE type = :type
                      AND (open_status IS NULL OR open_status = TRUE)
                      AND (delete_flag IS NULL OR delete_flag = FALSE)
                    ORDER BY id DESC
                    LIMIT 1
                    """)
                    .param("type", articleType)
                    .query(String.class)
                    .list();
            return rows.isEmpty() || rows.get(0) == null ? "" : rows.get(0).trim();
        } catch (DataAccessException e) {
            return "";
        }
    }

    private static String firstNonBlank(String... candidates) {
        for (String c : candidates) {
            if (c != null && !c.trim().isEmpty()) {
                return c.trim();
            }
        }
        return "";
    }
}
