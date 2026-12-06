package cn.lili.modules.system.entity.dto;

import cn.hutool.core.util.StrUtil;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serializable;
import java.util.function.Function;

/**
 * 邮箱设置（支持环境变量 LIROAM_MAIL_* 优先覆盖）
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
    private Integer port = DEFAULT_PORT;

    @Schema(description = "发送者邮箱账号")
    private String username;

    @Schema(description = "邮箱授权码")
    private String password;

    @Schema(description = "发件人显示名称（默认 轻游 Liroam）")
    private String fromName = DEFAULT_FROM_NAME;

    @Schema(description = "是否启用 SSL（默认 true）")
    private Boolean sslEnable = true;

    @Schema(description = "是否测试模式（默认 false，为 true 时固定验证码 111111 且不外发）")
    private Boolean isTestModel = false;

    /**
     * 基于库表配置与环境变量（LIROAM_MAIL_* 优先）合成生效配置。
     */
    public static EmailSetting resolve(EmailSetting base, Function<String, String> envReader) {
        EmailSetting target = new EmailSetting();
        if (base != null) {
            target.setHost(base.getHost());
            target.setPort(base.getPort() != null && base.getPort() > 0 ? base.getPort() : DEFAULT_PORT);
            target.setUsername(base.getUsername());
            target.setPassword(base.getPassword());
            target.setFromName(StrUtil.isNotBlank(base.getFromName()) ? base.getFromName() : DEFAULT_FROM_NAME);
            target.setSslEnable(base.getSslEnable() != null ? base.getSslEnable() : true);
            target.setIsTestModel(base.getIsTestModel() != null ? base.getIsTestModel() : false);
        }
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
                // 保留原有端口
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

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
