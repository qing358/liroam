package cn.lili.controller.common;

import cn.lili.common.enums.ResultCode;
import cn.lili.common.vo.ResultMessage;
import cn.lili.modules.email.EmailUtil;
import cn.lili.modules.verification.entity.enums.VerificationEnums;
import cn.lili.modules.verification.service.VerificationService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.inOrder;

/**
 * 买家端邮箱验证码发送控制器单元测试
 */
@ExtendWith(MockitoExtension.class)
class EmailBuyerControllerTest {

    @Mock
    private EmailUtil emailUtil;

    @Mock
    private VerificationService verificationService;

    @InjectMocks
    private EmailBuyerController emailBuyerController;

    @Test
    void getEmailCodeChecksSliderBeforeSendingEmailCode() {
        ResultMessage<Object> res = emailBuyerController.getEmailCode(
                "uuid-slider-1", "traveler@qq.com", VerificationEnums.LOGIN);

        InOrder order = inOrder(verificationService, emailUtil);
        order.verify(verificationService).check("uuid-slider-1", VerificationEnums.LOGIN);
        order.verify(emailUtil).sendEmailCode("traveler@qq.com", VerificationEnums.LOGIN, "uuid-slider-1");
        assertThat(res.isSuccess()).isTrue();
        assertThat(res.getCode()).isEqualTo(ResultCode.VERIFICATION_SEND_SUCCESS.code());
    }
}
