package cn.lili.modules.system.entity.dto;

import cn.hutool.core.util.StrUtil;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serializable;
import java.util.function.Function;

/**
 * 邮箱设置（优先采用后台 li_setting.EMAIL_SETTING 中配置的非空值，未配置字段回退环境变量 LIROAM_MAIL_*）
 *
 * @author Chopper
 * @since 2020/11/26 15:58
 */
@Data
public class EmailSetting implements Serializable {

    private static final long serialVersionUID = 7261037221941716140L;

    public static final int DEFAULT_PORT = 465;
    public static final String DEFAULT_FROM_NAME = "轻游 Liroam";

    @Schema(description = "邮箱服务器")
    private String host;

    @Schema(description = "SMTP 端口（默认 465）")
    private Integer port;

    @Schema(description = "发送者邮箱账号")
    private String username;

    @Schema(description = "邮箱授权码")
    private String password;

    @Schema(description = "发件人显示名称（默认 轻游 Liroam）")
    private String fromName;

    @Schema(description = "是否启用 SSL（默认 true）")
    private Boolean sslEnable;

    @Schema(description = "是否测试模式（默认 false，为 true 时固定验证码 111111 且不外发）")
    private Boolean isTestModel;

    /**
     * 基于库表配置与环境变量合成生效配置：库表（后台「设置 › 系统设置 › 邮箱配置」）非空值优先，未配置字段回退 LIROAM_MAIL_* 环境变量。
     */
    public static EmailSetting resolve(EmailSetting base, Function<String, String> envReader) {
        EmailSetting target = new EmailSetting();
        Function<String, String> env = envReader != null ? envReader : System::getenv;

        String envHost = trimToNull(env.apply("LIROAM_MAIL_HOST"));
        if (envHost != null) {
            target.setHost(envHost);
        }
        String envPort = trimToNull(env.apply("LIROAM_MAIL_PORT"));
        if (envPort != null) {
            try {
                int parsed = Integer.parseInt(envPort);
                if (parsed > 0) {
                    target.setPort(parsed);
                }
            } catch (NumberFormatException ignored) {
                // 忽略非法端口格式
            }
        }
        String envUsername = trimToNull(env.apply("LIROAM_MAIL_USERNAME"));
        if (envUsername != null) {
            target.setUsername(envUsername);
        }
        String envPassword = trimToNull(env.apply("LIROAM_MAIL_PASSWORD"));
        if (envPassword != null) {
            target.setPassword(envPassword);
        }
        String envFromName = trimToNull(env.apply("LIROAM_MAIL_FROM_NAME"));
        if (envFromName != null) {
            target.setFromName(envFromName);
        }
        String envSsl = trimToNull(env.apply("LIROAM_MAIL_SSL_ENABLE"));
        if (envSsl != null) {
            target.setSslEnable(Boolean.parseBoolean(envSsl));
        }
        String envTestMode = trimToNull(env.apply("LIROAM_MAIL_TEST_MODE"));
        if (envTestMode != null) {
            target.setIsTestModel(Boolean.parseBoolean(envTestMode));
        }

        if (base != null) {
            String dbHost = trimToNull(base.getHost());
            if (dbHost != null) {
                target.setHost(dbHost);
            }
            if (base.getPort() != null && base.getPort() > 0) {
                target.setPort(base.getPort());
            }
            String dbUsername = trimToNull(base.getUsername());
            if (dbUsername != null) {
                target.setUsername(dbUsername);
            }
            String dbPassword = trimToNull(base.getPassword());
            if (dbPassword != null) {
                target.setPassword(dbPassword);
            }
            String dbFromName = trimToNull(base.getFromName());
            if (dbFromName != null) {
                target.setFromName(dbFromName);
            }
            if (base.getSslEnable() != null) {
                target.setSslEnable(base.getSslEnable());
            }
            if (base.getIsTestModel() != null) {
                target.setIsTestModel(base.getIsTestModel());
            }
        }

        if (target.getPort() == null || target.getPort() <= 0) {
            target.setPort(DEFAULT_PORT);
        }
        if (StrUtil.isBlank(target.getFromName())) {
            target.setFromName(DEFAULT_FROM_NAME);
        }
        if (target.getSslEnable() == null) {
            target.setSslEnable(true);
        }
        if (target.getIsTestModel() == null) {
            target.setIsTestModel(false);
        }
        return target;
    }

    public void setUsername(String username) {
        this.username = username != null ? username.replace("&#64;", "@") : null;
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.replace("&#64;", "@").trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
