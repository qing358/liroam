package com.liroam.shell.payment;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import com.liroam.common.web.UserFacingException;
import com.liroam.payment.PaymentCoordinator;
import com.liroam.payment.PaymentCoordinator.AttemptStatusView;

import cn.lili.common.enums.ResultUtil;
import cn.lili.common.security.AuthUser;
import cn.lili.common.security.context.UserContext;
import cn.lili.common.vo.ResultMessage;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

@RestController
public class BuyerCashierRoutingController {

    public record CashierLaunchRequest(
            String orderType,
            String sn,
            String clientType,
            String paymentMethod,
            String returnUrl,
            String openId) {
    }

    private final ShellPaymentRoutingDelegate delegate;
    private final PaymentCoordinator coordinator;

    public BuyerCashierRoutingController(ShellPaymentRoutingDelegate delegate, PaymentCoordinator coordinator) {
        this.delegate = delegate;
        this.coordinator = coordinator;
    }

    @PostMapping("/buyer/payment/cashier/launch")
    public ResultMessage<Object> launch(
            @RequestBody(required = false) CashierLaunchRequest body,
            HttpServletRequest request,
            HttpServletResponse response) {
        if (body == null || body.orderType() == null || body.sn() == null || body.paymentMethod() == null) {
            throw new UserFacingException("支付参数不完整（需传 orderType、sn、paymentMethod）");
        }
        return delegate.launchStructured(
                body.orderType(),
                body.sn(),
                body.clientType(),
                body.paymentMethod(),
                body.returnUrl(),
                body.openId(),
                request);
    }

    @GetMapping("/buyer/payment/cashier/attempt/{attemptNo}/status")
    public ResultMessage<AttemptStatusView> pollAttemptStatus(@PathVariable String attemptNo) {
        AuthUser current = UserContext.getCurrentUser();
        String requesterMemberId = current != null ? current.getId() : null;
        return ResultUtil.data(coordinator.pollStatus(attemptNo, requesterMemberId));
    }

    @PostMapping("/buyer/payment/cashierCallback/notify/{channelCode}")
    public void handleCallbackNotify(
            @PathVariable String channelCode,
            HttpServletRequest request,
            HttpServletResponse response) {
        delegate.handleChannelNotify(channelCode, request, response);
    }
}
