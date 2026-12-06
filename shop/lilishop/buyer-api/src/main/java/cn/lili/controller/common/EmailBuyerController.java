package cn.lili.controller.common;

import cn.lili.cache.limit.annotation.LimitPoint;
import cn.lili.common.vo.ResultMessage;
import cn.lili.modules.email.EmailUtil;
import cn.lili.modules.verification.entity.enums.VerificationEnums;
import cn.lili.modules.verification.service.VerificationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.Parameters;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 邮箱验证码接口
 */
@RestController
@Tag(name = "邮箱验证码接口")
@RequestMapping("/buyer/common/email")
public class EmailBuyerController {

    @Autowired
    private EmailUtil emailUtil;
    @Autowired
    private VerificationService verificationService;

    @LimitPoint(name = "email_send", key = "email")
    @Parameters({
            @Parameter(name = "email", description = "电子邮箱"),
            @Parameter(name = "uuid", description = "uuid"),
    })
    @GetMapping("/{verificationEnums}/{email:.+}")
    @Operation(summary = "发送邮箱验证码,一分钟同一个ip请求1次")
    public ResultMessage<Object> getEmailCode(
            @RequestHeader String uuid,
            @PathVariable String email,
            @PathVariable VerificationEnums verificationEnums) {
        verificationService.check(uuid, verificationEnums);
        emailUtil.sendEmailCode(email, verificationEnums, uuid);
        return cn.lili.common.enums.ResultUtil.success(cn.lili.common.enums.ResultCode.VERIFICATION_SEND_SUCCESS);
    }
}
