package com.liroam.shell.payment;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import com.liroam.common.web.UserFacingException;
import com.liroam.payment.BuiltInChannels;
import com.liroam.payment.PaymentActionType;
import com.liroam.payment.PaymentChannelAdapter;
import com.liroam.payment.PaymentMethod;
import com.liroam.payment.PaymentRefundStatus;
import com.liroam.payment.PaymentTerminal;

import cn.lili.modules.payment.entity.RefundLog;
import cn.lili.modules.payment.entity.enums.CashierEnum;
import cn.lili.modules.payment.kit.dto.PayParam;
import cn.lili.modules.payment.kit.plugin.wallet.WalletPlugin;
import jakarta.servlet.http.HttpServletRequest;

public class WalletChannelAdapter implements PaymentChannelAdapter {

    private final WalletPlugin walletPlugin;

    public WalletChannelAdapter(WalletPlugin walletPlugin) {
        this.walletPlugin = walletPlugin;
    }

    @Override
    public String channelCode() {
        return BuiltInChannels.WALLET;
    }

    @Override
    public String displayName() {
        return "平台预存款余额";
    }

    @Override
    public Set<PaymentMethod> supportedMethods() {
        return EnumSet.of(PaymentMethod.WALLET);
    }

    @Override
    public Set<PaymentTerminal> supportedTerminals() {
        return EnumSet.allOf(PaymentTerminal.class);
    }

    @Override
    public ChannelReadiness checkReadiness(ChannelRuntimeConfig config) {
        return ChannelReadiness.ok("平台预存款余额就绪");
    }

    @Override
    public ProbeResult probe(ChannelRuntimeConfig config) {
        return new ProbeResult(true, "OK", "平台预存款余额就绪", Instant.now());
    }

    @Override
    public ChannelLaunchResult launch(ChannelRuntimeConfig config, ChannelLaunchCommand command) {
        if (CashierEnum.RECHARGE.name().equalsIgnoreCase(command.orderType())) {
            throw new UserFacingException("充值订单不支持使用余额支付");
        }
        PayParam payParam = new PayParam();
        payParam.setOrderType(command.orderType());
        payParam.setSn(command.sn());
        payParam.setClientType(command.terminal().name());

        HttpServletRequest req = currentRequest();
        walletPlugin.nativePay(req, payParam);

        return new ChannelLaunchResult(
                "WALLET_DIRECT",
                PaymentActionType.DIRECT,
                Map.of("paid", true, "tradeNo", command.attemptNo()),
                BuiltInChannels.WALLET,
                null,
                null,
                null,
                command.expireAt());
    }

    @Override
    public ChannelQueryResult query(ChannelRuntimeConfig config, ChannelQueryCommand command) {
        return new ChannelQueryResult(RemoteTradeState.PAID, 0L, command.attemptNo(), null, null,
                null, Instant.now(), "SUCCESS", null);
    }

    @Override
    public ChannelCloseResult close(ChannelRuntimeConfig config, ChannelCloseCommand command) {
        return new ChannelCloseResult(true, "余额无需关单");
    }

    @Override
    public ChannelNotifyResult parseAndVerifyNotify(ChannelRuntimeConfig config, RawNotifyRequest request) {
        throw new UserFacingException("余额支付为同步扣款，无异步通知");
    }

    @Override
    public ChannelRefundResult refund(ChannelRuntimeConfig config, ChannelRefundCommand command) {
        double yuan = BigDecimal.valueOf(command.refundFen()).movePointLeft(2).doubleValue();
        RefundLog log = RefundLog.builder()
                .isRefund(false)
                .totalAmount(yuan)
                .payPrice(yuan)
                .paymentName(PaymentMethod.WALLET.name())
                .paymentReceivableNo(command.originTradeNo())
                .outOrderNo(command.refundAttemptNo())
                .orderSn(command.liOrderSn())
                .refundReason(command.reason())
                .build();
        walletPlugin.refund(log);
        return new ChannelRefundResult(PaymentRefundStatus.SUCCEEDED, command.refundAttemptNo(), null, null);
    }

    private static HttpServletRequest currentRequest() {
        var attrs = RequestContextHolder.getRequestAttributes();
        return attrs instanceof ServletRequestAttributes sra ? sra.getRequest() : null;
    }
}
