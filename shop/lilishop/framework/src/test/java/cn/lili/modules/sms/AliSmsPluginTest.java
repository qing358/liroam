package cn.lili.modules.sms;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import cn.lili.common.enums.ResultCode;
import cn.lili.common.exception.ServiceException;
import cn.lili.modules.sms.plugin.impl.AliSmsPlugin;
import cn.lili.modules.system.entity.dto.SmsSetting;
import com.aliyun.dysmsapi20170525.Client;
import com.aliyun.dysmsapi20170525.models.SendSmsRequest;
import com.aliyun.dysmsapi20170525.models.SendSmsResponse;
import com.aliyun.dysmsapi20170525.models.SendSmsResponseBody;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 阿里云短信插件：服务商未受理时如实失败，日志不含完整手机号与验证码。
 */
class AliSmsPluginTest {

    private static final String MOBILE = "13812345678";
    private static final String CODE = "482915";

    private Client client;
    private ListAppender<ILoggingEvent> appender;
    private Logger logger;

    @BeforeEach
    void setUp() {
        client = mock(Client.class);
        logger = (Logger) LoggerFactory.getLogger(AliSmsPlugin.class);
        appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
    }

    @AfterEach
    void tearDown() {
        logger.detachAppender(appender);
    }

    private AliSmsPlugin plugin(Client c) {
        return new AliSmsPlugin(new SmsSetting()) {
            @Override
            public Client createClient() {
                return c;
            }
        };
    }

    private static SendSmsResponse response(String code) {
        return new SendSmsResponse().setBody(new SendSmsResponseBody().setCode(code).setMessage("触发号码天级流控"));
    }

    private void send(AliSmsPlugin p) {
        p.sendSmsCode("轻游", MOBILE, Map.of("code", CODE), "SMS_LOGIN");
    }

    @Test
    void acceptedResponseSendsWithoutError() throws Exception {
        when(client.sendSms(any(SendSmsRequest.class))).thenReturn(response("OK"));
        assertThatCode(() -> send(plugin(client))).doesNotThrowAnyException();
    }

    @Test
    void rejectedResponseFailsAsSmsSendError() throws Exception {
        when(client.sendSms(any(SendSmsRequest.class))).thenReturn(response("isv.BUSINESS_LIMIT_CONTROL"));
        assertThatThrownBy(() -> send(plugin(client)))
                .isInstanceOf(ServiceException.class)
                .extracting(e -> ((ServiceException) e).getResultCode())
                .isEqualTo(ResultCode.SMS_SEND_ERROR);
        assertThat(logText()).contains("isv.BUSINESS_LIMIT_CONTROL");
        assertLogMasked();
    }

    @Test
    void transportExceptionFailsAsSmsSendError() throws Exception {
        when(client.sendSms(any(SendSmsRequest.class))).thenThrow(new RuntimeException("connect timed out"));
        assertThatThrownBy(() -> send(plugin(client)))
                .isInstanceOf(ServiceException.class)
                .extracting(e -> ((ServiceException) e).getResultCode())
                .isEqualTo(ResultCode.SMS_SEND_ERROR);
        assertLogMasked();
    }

    @Test
    void clientInitFailureFailsAsSmsSendError() {
        assertThatThrownBy(() -> send(plugin(null)))
                .isInstanceOf(ServiceException.class)
                .extracting(e -> ((ServiceException) e).getResultCode())
                .isEqualTo(ResultCode.SMS_SEND_ERROR);
    }

    private String logText() {
        StringBuilder sb = new StringBuilder();
        appender.list.forEach(e -> {
            sb.append(e.getFormattedMessage()).append('\n');
            if (e.getThrowableProxy() != null) {
                sb.append(e.getThrowableProxy().getMessage()).append('\n');
            }
        });
        return sb.toString();
    }

    private void assertLogMasked() {
        assertThat(appender.list).isNotEmpty();
        assertThat(logText()).doesNotContain(MOBILE).doesNotContain(CODE);
    }
}
