package com.liroam.shell.refund;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.support.StaticApplicationContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionOperations;

import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.liroam.refund.ShellRefundGateway.Outcome;
import com.liroam.refund.ShellRefundGateway.Result;

import cn.lili.common.event.TransactionCommitSendMQEvent;
import cn.lili.common.properties.RocketmqCustomProperties;
import cn.lili.common.utils.SpringContextUtil;
import cn.lili.modules.order.aftersale.entity.dos.AfterSale;
import cn.lili.modules.order.aftersale.service.AfterSaleService;
import cn.lili.modules.order.aftersale.support.AfterSaleOrderItemSyncSupport;
import cn.lili.modules.order.order.entity.dos.Order;
import cn.lili.modules.order.order.entity.dos.OrderItem;
import cn.lili.modules.order.order.service.OrderItemService;
import cn.lili.modules.order.order.service.OrderService;
import cn.lili.modules.order.order.service.StoreFlowService;
import cn.lili.modules.payment.entity.RefundLog;
import cn.lili.modules.payment.kit.RefundSupport;
import cn.lili.modules.payment.kit.plugin.wallet.WalletPlugin;
import cn.lili.modules.payment.service.RefundLogService;
import cn.lili.modules.promotion.service.GiftCardCashService;
import cn.lili.modules.wallet.entity.dto.MemberWalletUpdateDTO;
import cn.lili.modules.wallet.service.MemberWalletService;

/**
 * 原路退款网关（K6 小验证即本测试）：真 {@link RefundSupport} + 真 {@link WalletPlugin}，壳服务用记录型假实现。
 * 证明：后台线程无登录态也能按订单属主退款；同一退款单只向渠道退一次；渠道失败如实返回并整体回滚，可重新提交。
 */
class ShellOriginalRefundsTest {

    private final List<AfterSale> afterSales = new ArrayList<>();
    private final List<RefundLog> refundLogs = new ArrayList<>();
    private final List<Object> published = new ArrayList<>();
    private MemberWalletService wallet;
    private StoreFlowService storeFlows;
    private ShellOriginalRefunds gateway;

    @BeforeEach
    void setUp() {
        SecurityContextHolder.clearContext();
        Order order = new Order();
        order.setSn("O-1");
        order.setMemberId("m1");
        order.setMemberName("买家一");
        order.setStoreId("store-1");
        order.setStoreName("轻游自营");
        order.setPayStatus("PAID");
        order.setPaymentMethod("WALLET");
        order.setTradeSn("T-1");
        OrderService orders = mock(OrderService.class);
        when(orders.getBySn("O-1")).thenReturn(order);
        OrderItem item = new OrderItem();
        item.setSn("OI-1");
        item.setOrderSn("O-1");
        item.setSkuId("sku-1");
        item.setGoodsId("g-1");
        item.setGoodsName("日本 5 天 每日 1GB");
        item.setNum(2);
        item.setFlowPrice(30.01);
        OrderItemService items = mock(OrderItemService.class);
        when(items.getBySn("OI-1")).thenReturn(item);

        AfterSaleService afterSaleService = mock(AfterSaleService.class);
        when(afterSaleService.save(any(AfterSale.class))).thenAnswer(inv -> afterSales.add(inv.getArgument(0)));
        when(afterSaleService.list(any(Wrapper.class))).thenAnswer(inv -> List.copyOf(afterSales));
        when(afterSaleService.update(any(AfterSale.class), any())).thenReturn(true);

        RefundLogService logs = mock(RefundLogService.class);
        when(logs.save(any(RefundLog.class))).thenAnswer(inv -> refundLogs.add(inv.getArgument(0)));
        when(logs.list(any(Wrapper.class))).thenAnswer(inv -> List.copyOf(refundLogs));
        when(logs.count(any())).thenAnswer(inv -> refundLogs.stream().filter(l -> Boolean.TRUE.equals(l.getIsRefund())).count());

        wallet = mock(MemberWalletService.class);
        WalletPlugin walletPlugin = new WalletPlugin();
        RedissonClient redisson = mock(RedissonClient.class);
        when(redisson.getLock(anyString())).thenReturn(mock(RLock.class));
        ReflectionTestUtils.setField(walletPlugin, "memberWalletService", wallet);
        ReflectionTestUtils.setField(walletPlugin, "refundLogService", logs);
        ReflectionTestUtils.setField(walletPlugin, "redisson", redisson);
        StaticApplicationContext context = new StaticApplicationContext();
        context.getBeanFactory().registerSingleton("walletPlugin", walletPlugin);
        new SpringContextUtil().setApplicationContext(context);

        storeFlows = mock(StoreFlowService.class);
        GiftCardCashService giftCards = mock(GiftCardCashService.class);
        when(giftCards.resolveChannelRefundAfterGiftCardForAfterSale(any()))
                .thenAnswer(inv -> BigDecimal.valueOf(((AfterSale) inv.getArgument(0)).getActualRefundPrice()));
        RefundSupport refundSupport = new RefundSupport(storeFlows, orders, giftCards);

        ApplicationEventPublisher events = published::add;
        RocketmqCustomProperties mq = new RocketmqCustomProperties();
        mq.setAfterSaleTopic("after-sale-topic");
        gateway = new ShellOriginalRefunds(rollbackOnFailure(), orders, items, afterSaleService, mock(AfterSaleOrderItemSyncSupport.class),
                refundSupport, logs, events, mq, Clock.fixed(Instant.parse("2026-11-28T12:00:00Z"), ZoneOffset.UTC));
    }

    @AfterEach
    void tearDown() {
        new SpringContextUtil().setApplicationContext(new StaticApplicationContext());
    }

    /** 模拟事务：回调抛异常时撤销本次写入的售后单与退款流水（与真库回滚一致）。 */
    private TransactionOperations rollbackOnFailure() {
        return new TransactionOperations() {
            @Override
            public <T> T execute(TransactionCallback<T> action) {
                int sales = afterSales.size();
                int logs = refundLogs.size();
                try {
                    return action.doInTransaction(null);
                } catch (RuntimeException e) {
                    afterSales.subList(sales, afterSales.size()).clear();
                    refundLogs.subList(logs, refundLogs.size()).clear();
                    throw e;
                }
            }
        };
    }

    @Test
    void walletRefund_withoutLogin_refundsOrderOwnerOnceAndRecordsShellFlow() {
        Result result = gateway.refund(41, "O-1", "OI-1", 1500, "行程取消");

        assertThat(result.outcome()).isEqualTo(Outcome.SUCCEEDED);
        ArgumentCaptor<MemberWalletUpdateDTO> credit = ArgumentCaptor.forClass(MemberWalletUpdateDTO.class);
        verify(wallet).increase(credit.capture());
        assertThat(credit.getValue()).extracting(MemberWalletUpdateDTO::getMemberId, MemberWalletUpdateDTO::getMoney).containsExactly("m1", 15.0);
        assertThat(afterSales).singleElement().satisfies(a -> {
            assertThat(a.getSn()).isEqualTo(ShellOriginalRefunds.afterSaleSn(41));
            assertThat(a).extracting(AfterSale::getMemberId, AfterSale::getOrderSn, AfterSale::getOrderItemSn, AfterSale::getNum,
                    AfterSale::getServiceType, AfterSale::getRefundWay, AfterSale::getServiceStatus, AfterSale::getActualRefundPrice)
                    .containsExactly("m1", "O-1", "OI-1", 1, "RETURN_MONEY", "ORIGINAL", "COMPLETE", 15.0);
        });
        assertThat(refundLogs).singleElement().extracting(RefundLog::getAfterSaleNo, RefundLog::getIsRefund, RefundLog::getTotalAmount)
                .containsExactly(ShellOriginalRefunds.afterSaleSn(41), true, 15.0);
        verify(storeFlows).refundOrder(any(AfterSale.class));
        assertThat(published).singleElement().isInstanceOf(TransactionCommitSendMQEvent.class);

        Result again = gateway.refund(41, "O-1", "OI-1", 1500, "行程取消");

        assertThat(again.outcome()).isEqualTo(Outcome.SUCCEEDED);
        verify(wallet, times(1)).increase(any());
        assertThat(afterSales).hasSize(1);
        assertThat(gateway.progress(41)).get().extracting(Result::outcome).isEqualTo(Outcome.SUCCEEDED);
    }

    @Test
    void neverSubmitted_hasNoProgress() {
        assertThat(gateway.progress(7)).isEqualTo(Optional.empty());
    }

    @Test
    void channelFailure_isReturnedRolledBackAndCanBeSubmittedAgain() {
        doThrow(new RuntimeException("数据库死锁")).when(wallet).increase(any());

        Result failed = gateway.refund(42, "O-1", "OI-1", 1500, null);

        assertThat(failed.outcome()).isEqualTo(Outcome.FAILED);
        assertThat(failed.detail()).contains("余额退款失败");
        assertThat(afterSales).isEmpty();
        assertThat(gateway.progress(42)).isEmpty();

        doAnswer(inv -> true).when(wallet).increase(any());
        assertThat(gateway.refund(42, "O-1", "OI-1", 1500, null).outcome()).isEqualTo(Outcome.SUCCEEDED);
    }

    @Test
    void asyncChannelWithoutConfirmation_isPending_thenFailedWhenCallbackSaysSo() {
        RefundLog submitted = RefundLog.builder().afterSaleNo(ShellOriginalRefunds.afterSaleSn(43)).orderSn("O-1").isRefund(false).build();
        AfterSale sale = new AfterSale();
        sale.setSn(ShellOriginalRefunds.afterSaleSn(43));
        afterSales.add(sale);
        refundLogs.add(submitted);

        assertThat(gateway.progress(43)).get().extracting(Result::outcome).isEqualTo(Outcome.PENDING);
        verify(wallet, never()).increase(any());

        submitted.setErrorMessage("微信退款异步通知非成功状态: ABNORMAL");
        assertThat(gateway.progress(43)).get().extracting(Result::outcome, Result::detail)
                .containsExactly(Outcome.FAILED, "微信退款异步通知非成功状态: ABNORMAL");
    }

    @Test
    void refusesWrongOrderUnpaidOrderAndAmountAboveLinePaid() {
        assertThat(gateway.refund(44, "O-1", "OI-1", 3002, null)).extracting(Result::outcome, Result::detail)
                .containsExactly(Outcome.FAILED, "退款金额超过订单行实付");
        assertThat(gateway.refund(45, "O-X", "OI-1", 100, null)).extracting(Result::outcome, Result::detail)
                .containsExactly(Outcome.FAILED, "找不到已支付的商城订单 O-X");
        verify(wallet, never()).increase(any());
        assertThat(afterSales).isEmpty();
    }
}
