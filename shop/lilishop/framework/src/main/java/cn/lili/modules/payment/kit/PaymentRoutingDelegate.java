package cn.lili.modules.payment.kit;

import cn.lili.common.utils.SpringContextUtil;
import cn.lili.common.vo.ResultMessage;
import cn.lili.modules.order.order.entity.dos.Order;
import cn.lili.modules.payment.entity.RefundLog;
import cn.lili.modules.payment.entity.enums.PaymentClientEnum;
import cn.lili.modules.payment.entity.enums.PaymentMethodEnum;
import cn.lili.modules.payment.kit.dto.PayParam;
import cn.lili.modules.payment.kit.params.dto.CashierParam.CashierMethodOption;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.ApplicationContext;

import java.util.List;
import java.util.Optional;

/**
 * 多通道支付路由与原路退款扩展委托接口（由自研防腐桥接层实现；未注册时壳保持原有插件行为）。
 */
public interface PaymentRoutingDelegate {

    record WechatShippingOverride(
            String wechatTransactionId,
            String mpAppId,
            boolean aggregateChannel) {
    }

    /**
     * 解析指定客户端与订单类型下可展示给买家前端的支付方式列表（绝不含底层收单通道品牌词）。
     */
    List<CashierMethodOption> resolveAvailableMethods(String clientType, String orderType);

    /**
     * 统一发起支付并固化支付尝试单快照。
     */
    ResultMessage<Object> launchPayment(
            PaymentMethodEnum paymentMethodEnum,
            PaymentClientEnum paymentClientEnum,
            HttpServletRequest request,
            HttpServletResponse response,
            PayParam payParam);

    /**
     * 处理非直连枚举路径的收单通道异步回调通知（原始请求字节流验签）。
     */
    void handleChannelNotify(String channelCode, HttpServletRequest request, HttpServletResponse response);

    /**
     * 若订单由自研尝试单入账，则严格按原成功尝试单锁定的通道与终端原路退款并记录 RefundLog，返回 true；
     * 若属无尝试单的历史存量订单，返回 false 交由原支付插件处理。
     */
    boolean tryOriginalRefund(RefundLog refundLog);

    /**
     * 超时未付取消前主动查单补偿与关单：
     * - 返回 Optional.of(true)：渠道实际已支付并已完成补单入账，调用方严禁再取消订单；
     * - 返回 Optional.of(false)：存在尝试单且均未支付，已关闭外部预下单，调用方可继续执行系统取消；
     * - 返回 Optional.empty()：该订单无自研尝试单记录，回退原壳查单关单逻辑。
     */
    Optional<Boolean> checkAndCloseBeforeCancel(Order unpaidOrder);

    /**
     * 为微信小程序虚拟发货上报提供聚合收单场景下的真实微信交易单号（acc_trade_no）与小程序 AppID。
     */
    Optional<WechatShippingOverride> resolveWechatShippingOverride(String orderSn);

    static Optional<PaymentRoutingDelegate> lookup(PaymentRoutingDelegate explicit) {
        if (explicit != null) {
            return Optional.of(explicit);
        }
        try {
            ApplicationContext ctx = SpringContextUtil.getApplicationContext();
            if (ctx != null && ctx.getBeanNamesForType(PaymentRoutingDelegate.class).length > 0) {
                return Optional.of(ctx.getBean(PaymentRoutingDelegate.class));
            }
        } catch (Exception ignored) {
            // Fall back to default shell plugin flow when context has no delegate
        }
        return Optional.empty();
    }
}
