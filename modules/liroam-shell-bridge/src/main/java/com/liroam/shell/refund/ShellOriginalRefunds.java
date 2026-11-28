package com.liroam.shell.refund;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.Date;
import java.util.List;
import java.util.Optional;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.support.TransactionOperations;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.liroam.refund.ShellRefundGateway;

import cn.hutool.json.JSONUtil;
import cn.lili.common.event.TransactionCommitSendMQEvent;
import cn.lili.common.properties.RocketmqCustomProperties;
import cn.lili.modules.order.aftersale.entity.dos.AfterSale;
import cn.lili.modules.order.aftersale.service.AfterSaleService;
import cn.lili.modules.order.aftersale.support.AfterSaleOrderItemSyncSupport;
import cn.lili.modules.order.order.entity.dos.Order;
import cn.lili.modules.order.order.entity.dos.OrderItem;
import cn.lili.modules.order.order.entity.enums.PayStatusEnum;
import cn.lili.modules.order.order.service.OrderItemService;
import cn.lili.modules.order.order.service.OrderService;
import cn.lili.modules.order.trade.entity.enums.AfterSaleRefundWayEnum;
import cn.lili.modules.order.trade.entity.enums.AfterSaleStatusEnum;
import cn.lili.modules.order.trade.entity.enums.AfterSaleTypeEnum;
import cn.lili.modules.payment.entity.RefundLog;
import cn.lili.modules.payment.kit.RefundSupport;
import cn.lili.modules.payment.service.RefundLogService;
import cn.lili.rocketmq.tags.AfterSaleTagsEnum;

/**
 * 原路退款（K6）：按退款单建一张壳售后单（单号由退款单号派生，即幂等键），走壳 {@link RefundSupport}
 * （礼品卡 → 订单支付方式对应插件 → 店铺退款流水），再按壳售后完成发 MQ（订单行退款标记、优惠券、分销照壳口径）。
 * 不走壳 {@code saveAfterSale}/{@code review}：那条路按登录用户取会员，且未发货订单行不许售后。
 * 同一事务内建单与退款，插件抛错整体回滚并如实返回失败；已有售后单只读进度，不再向渠道发第二次退款。
 */
public class ShellOriginalRefunds implements ShellRefundGateway {

    private final TransactionOperations tx;
    private final OrderService orders;
    private final OrderItemService orderItems;
    private final AfterSaleService afterSales;
    private final AfterSaleOrderItemSyncSupport itemSync;
    private final RefundSupport refundSupport;
    private final RefundLogService refundLogs;
    private final ApplicationEventPublisher events;
    private final RocketmqCustomProperties mq;
    private final Clock clock;

    public ShellOriginalRefunds(TransactionOperations tx, OrderService orders, OrderItemService orderItems, AfterSaleService afterSales,
            AfterSaleOrderItemSyncSupport itemSync, RefundSupport refundSupport, RefundLogService refundLogs, ApplicationEventPublisher events,
            RocketmqCustomProperties mq, Clock clock) {
        this.tx = tx;
        this.orders = orders;
        this.orderItems = orderItems;
        this.afterSales = afterSales;
        this.itemSync = itemSync;
        this.refundSupport = refundSupport;
        this.refundLogs = refundLogs;
        this.events = events;
        this.mq = mq;
        this.clock = clock;
    }

    /** 壳售后单号：退款单号派生，一张退款单至多一张壳售后单。 */
    public static String afterSaleSn(long refundCaseId) {
        return "LRF" + refundCaseId;
    }

    @Override
    public Result refund(long refundCaseId, String orderSn, String orderItemSn, long amountFen, String reason) {
        Optional<Result> known = progress(refundCaseId);
        if (known.isPresent()) {
            return known.get();
        }
        Order order = orderSn == null ? null : orders.getBySn(orderSn);
        if (order == null || !PayStatusEnum.PAID.name().equals(order.getPayStatus())) {
            return failed("找不到已支付的商城订单 " + orderSn);
        }
        OrderItem item = orderItemSn == null ? null : orderItems.getBySn(orderItemSn);
        if (item == null || !orderSn.equals(item.getOrderSn())) {
            return failed("订单 " + orderSn + " 里没有订单行 " + orderItemSn);
        }
        if (amountFen <= 0 || amountFen > BigDecimal.valueOf(item.getFlowPrice()).movePointRight(2).longValue()) {
            return failed("退款金额超过订单行实付");
        }
        AfterSale sale = afterSale(afterSaleSn(refundCaseId), order, item, BigDecimal.valueOf(amountFen).movePointLeft(2).doubleValue(), reason);
        try {
            tx.execute(status -> {
                afterSales.save(sale);
                itemSync.updateOrderItemAfterSaleStatus(sale);
                refundSupport.refund(sale);
                sale.setServiceStatus(AfterSaleStatusEnum.COMPLETE.name());
                sale.setRefundTime(Date.from(clock.instant()));
                afterSales.update(sale, new LambdaUpdateWrapper<AfterSale>().eq(AfterSale::getSn, sale.getSn()));
                events.publishEvent(new TransactionCommitSendMQEvent(this, mq.getAfterSaleTopic(), AfterSaleTagsEnum.AFTER_SALE_STATUS_CHANGE.name(),
                        JSONUtil.toJsonStr(sale)));
                return null;
            });
        } catch (RuntimeException e) {
            return failed(e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
        }
        return progress(refundCaseId).orElseGet(() -> new Result(Outcome.SUCCEEDED, null));
    }

    /** 有壳售后单才算提交过：任一流水已退 = 成功；无流水 = 礼品卡全额退回；最近一条带错误 = 失败；否则等渠道回调。 */
    @Override
    public Optional<Result> progress(long refundCaseId) {
        String sn = afterSaleSn(refundCaseId);
        boolean submitted = afterSales.list(new LambdaQueryWrapper<AfterSale>().eq(AfterSale::getSn, sn)).stream()
                .anyMatch(a -> sn.equals(a.getSn()));
        if (!submitted) {
            return Optional.empty();
        }
        List<RefundLog> logs = refundLogs.list(new LambdaQueryWrapper<RefundLog>().eq(RefundLog::getAfterSaleNo, sn)).stream()
                .filter(l -> sn.equals(l.getAfterSaleNo())).toList();
        if (logs.isEmpty()) {
            return Optional.of(new Result(Outcome.SUCCEEDED, "礼品卡全额退回"));
        }
        Optional<RefundLog> refunded = logs.stream().filter(l -> Boolean.TRUE.equals(l.getIsRefund())).findFirst();
        if (refunded.isPresent()) {
            return Optional.of(new Result(Outcome.SUCCEEDED, refunded.get().getReceivableNo()));
        }
        String error = logs.getLast().getErrorMessage();
        return Optional.of(error == null || error.isBlank() ? new Result(Outcome.PENDING, null) : new Result(Outcome.FAILED, error));
    }

    private static AfterSale afterSale(String sn, Order order, OrderItem item, double amount, String reason) {
        AfterSale sale = new AfterSale();
        sale.setSn(sn);
        sale.setOrderSn(order.getSn());
        sale.setOrderItemSn(item.getSn());
        sale.setTradeSn(order.getTradeSn());
        sale.setMemberId(order.getMemberId());
        sale.setMemberName(order.getMemberName());
        sale.setStoreId(order.getStoreId());
        sale.setStoreName(order.getStoreName());
        sale.setGoodsId(item.getGoodsId());
        sale.setSkuId(item.getSkuId());
        sale.setGoodsName(item.getGoodsName());
        sale.setGoodsImage(item.getImage());
        sale.setSpecs(item.getSpecs());
        sale.setFlowPrice(item.getFlowPrice());
        sale.setNum(1);
        sale.setReason(reason == null || reason.isBlank() ? "轻游退款" : reason);
        sale.setServiceType(AfterSaleTypeEnum.RETURN_MONEY.name());
        sale.setRefundWay(AfterSaleRefundWayEnum.ORIGINAL.name());
        sale.setServiceStatus(AfterSaleStatusEnum.APPLY.name());
        sale.setApplyRefundPrice(amount);
        sale.setActualRefundPrice(amount);
        sale.setPayOrderNo(order.getReceivableNo());
        return sale;
    }

    private static Result failed(String detail) {
        return new Result(Outcome.FAILED, detail);
    }
}
