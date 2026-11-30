package com.liroam.shell.payment;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

import com.liroam.payment.BuiltInChannels;
import com.liroam.payment.OrderSettlementPort;

import cn.lili.modules.order.order.entity.dos.Order;
import cn.lili.modules.order.order.entity.enums.OrderStatusEnum;
import cn.lili.modules.order.order.entity.enums.PayStatusEnum;
import cn.lili.modules.order.order.service.OrderService;
import cn.lili.modules.payment.entity.enums.CashierEnum;
import cn.lili.modules.payment.kit.dto.PayParam;
import cn.lili.modules.payment.kit.dto.PaymentSuccessParams;
import cn.lili.modules.payment.service.PaymentService;

public class ShellOrderSettlementAdapter implements OrderSettlementPort {

    private final OrderService orderService;
    private final PaymentService paymentService;

    public ShellOrderSettlementAdapter(OrderService orderService, PaymentService paymentService) {
        this.orderService = orderService;
        this.paymentService = paymentService;
    }

    @Override
    public SettlementOutcome settlePaid(PaymentAttemptRecord attempt) {
        // WALLET synchronous payment already ran PaymentService.success inside WalletPlugin
        if (BuiltInChannels.WALLET.equalsIgnoreCase(attempt.channelCode())) {
            return SettlementOutcome.SETTLED_WINNER;
        }

        String receivableNo = firstNonBlank(attempt.channelLogNo(), attempt.channelTradeNo(), attempt.attemptNo());

        if (CashierEnum.ORDER.name().equalsIgnoreCase(attempt.orderType())
                || CashierEnum.TRADE.name().equalsIgnoreCase(attempt.orderType())) {
            List<String> targetOrderSns = attempt.orderSns() != null && !attempt.orderSns().isEmpty()
                    ? attempt.orderSns()
                    : (attempt.liOrderSn() != null ? List.of(attempt.liOrderSn()) : List.of());

            for (String orderSn : targetOrderSns) {
                Order existing = orderService.getBySn(orderSn);
                if (existing == null) {
                    continue;
                }
                if (OrderStatusEnum.CANCELLED.name().equals(existing.getOrderStatus())) {
                    return SettlementOutcome.ORDER_CANCELLED;
                }
                if (PayStatusEnum.PAID.name().equals(existing.getPayStatus())) {
                    if (receivableNo.equals(existing.getReceivableNo()) || attempt.settledOrderWinner()) {
                        return SettlementOutcome.ALREADY_SETTLED_SAME_ATTEMPT;
                    }
                    return SettlementOutcome.ALREADY_PAID_BY_OTHER;
                }
            }
        }

        PayParam payParam = new PayParam();
        payParam.setOrderType(attempt.orderType());
        payParam.setSn(attempt.sn());
        payParam.setClientType(attempt.terminal().name());

        double yuanPrice = BigDecimal.valueOf(attempt.amountFen())
                .movePointLeft(2)
                .setScale(2, RoundingMode.HALF_UP)
                .doubleValue();

        PaymentSuccessParams params = new PaymentSuccessParams(
                attempt.paymentMethod().name(),
                receivableNo,
                yuanPrice,
                payParam);
        paymentService.success(params);

        // Re-check post-settlement state in case a concurrent thread won or cancelled just before CAS
        if (attempt.liOrderSn() != null && !attempt.liOrderSn().isBlank()) {
            Order after = orderService.getBySn(attempt.liOrderSn());
            if (after != null) {
                if (OrderStatusEnum.CANCELLED.name().equals(after.getOrderStatus())) {
                    return SettlementOutcome.ORDER_CANCELLED;
                }
                if (PayStatusEnum.PAID.name().equals(after.getPayStatus())
                        && after.getReceivableNo() != null
                        && !receivableNo.equals(after.getReceivableNo())) {
                    return SettlementOutcome.ALREADY_PAID_BY_OTHER;
                }
            }
        }
        return SettlementOutcome.SETTLED_WINNER;
    }

    private static String firstNonBlank(String... values) {
        for (String v : values) {
            if (v != null && !v.isBlank()) {
                return v.trim();
            }
        }
        return "";
    }
}
