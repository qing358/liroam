package com.liroam.shell.payment;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.springframework.core.env.Environment;

import com.liroam.common.web.UserFacingException;
import com.liroam.ops.feature.ShellFeatures;
import com.liroam.payment.BuiltInChannels;
import com.liroam.payment.OrderSettlementPort.PaymentAttemptRecord;
import com.liroam.payment.PaymentChannelAdapter.NotifyHttpAck;
import com.liroam.payment.PaymentChannelAdapter.RawNotifyRequest;
import com.liroam.payment.PaymentCoordinator;
import com.liroam.payment.PaymentCoordinator.CancelCheckOutcome;
import com.liroam.payment.PaymentCoordinator.LaunchPaymentCommand;
import com.liroam.payment.PaymentCoordinator.LaunchPaymentResult;
import com.liroam.payment.PaymentCoordinator.OriginalRefundCommand;
import com.liroam.payment.PaymentCoordinator.OriginalRefundOutcome;
import com.liroam.payment.PaymentMethod;
import com.liroam.payment.PaymentRefundStatus;
import com.liroam.payment.PaymentRoutingService;
import com.liroam.payment.PaymentRoutingService.AvailableMethodView;
import com.liroam.payment.PaymentTerminal;

import cn.lili.common.enums.ResultCode;
import cn.lili.common.enums.ResultUtil;
import cn.lili.common.exception.ServiceException;
import cn.lili.common.security.AuthUser;
import cn.lili.common.security.context.UserContext;
import cn.lili.common.vo.ResultMessage;
import cn.lili.modules.connect.entity.Connect;
import cn.lili.modules.connect.entity.enums.SourceEnum;
import cn.lili.modules.connect.service.ConnectService;
import cn.lili.modules.member.entity.dto.ConnectQueryDTO;
import cn.lili.modules.order.order.entity.dos.Order;
import cn.lili.modules.order.order.service.OrderService;
import cn.lili.modules.payment.entity.RefundLog;
import cn.lili.modules.payment.entity.enums.CashierEnum;
import cn.lili.modules.payment.entity.enums.PaymentClientEnum;
import cn.lili.modules.payment.entity.enums.PaymentMethodEnum;
import cn.lili.modules.payment.kit.PaymentRoutingDelegate;
import cn.lili.modules.payment.kit.core.kit.IpKit;
import cn.lili.modules.payment.kit.dto.PayParam;
import cn.lili.modules.payment.kit.params.CashierExecute;
import cn.lili.modules.payment.kit.params.dto.CashierParam;
import cn.lili.modules.payment.kit.params.dto.CashierParam.CashierMethodOption;
import cn.lili.modules.payment.service.RefundLogService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

public class ShellPaymentRoutingDelegate implements PaymentRoutingDelegate {

    private static final String FEATURE_DEPOSIT = "deposit";
    private static final Set<String> PAID_MEMBER_ALLOWED_METHODS = Set.of("WECHAT", "ALIPAY", "WALLET");

    private final PaymentRoutingService routingService;
    private final PaymentCoordinator coordinator;
    private final List<CashierExecute> cashierExecutes;
    private final OrderService orderService;
    private final RefundLogService refundLogService;
    private final ConnectService connectService;
    private final ShellFeatures shellFeatures;
    private final Environment environment;

    public ShellPaymentRoutingDelegate(
            PaymentRoutingService routingService,
            PaymentCoordinator coordinator,
            List<CashierExecute> cashierExecutes,
            OrderService orderService,
            RefundLogService refundLogService,
            ConnectService connectService,
            ShellFeatures shellFeatures,
            Environment environment) {
        this.routingService = routingService;
        this.coordinator = coordinator;
        this.cashierExecutes = cashierExecutes == null ? List.of() : List.copyOf(cashierExecutes);
        this.orderService = orderService;
        this.refundLogService = refundLogService;
        this.connectService = connectService;
        this.shellFeatures = shellFeatures;
        this.environment = environment;
    }

    @Override
    public List<CashierMethodOption> resolveAvailableMethods(String clientType, String orderType) {
        PaymentTerminal terminal = PaymentTerminal.resolve(clientType);
        boolean walletEnabled = isWalletFeatureEnabled() && !CashierEnum.RECHARGE.name().equalsIgnoreCase(orderType);

        List<AvailableMethodView> available = routingService.availableMethods(terminal, walletEnabled);
        return available.stream()
                .filter(m -> !CashierEnum.PAID_MEMBER.name().equalsIgnoreCase(orderType)
                        || PAID_MEMBER_ALLOWED_METHODS.contains(m.method()))
                .map(m -> new CashierMethodOption(m.method(), m.label(), m.sortOrder()))
                .toList();
    }

    @Override
    public ResultMessage<Object> launchPayment(
            PaymentMethodEnum paymentMethodEnum,
            PaymentClientEnum paymentClientEnum,
            HttpServletRequest request,
            HttpServletResponse response,
            PayParam payParam) {
        String rawClient = payParam.getClientType() != null && !payParam.getClientType().isBlank()
                ? payParam.getClientType()
                : (paymentClientEnum != null ? paymentClientEnum.name() : "PC");
        return launchStructured(
                payParam.getOrderType(),
                payParam.getSn(),
                rawClient,
                paymentMethodEnum.name(),
                request != null ? request.getParameter("returnUrl") : null,
                request != null ? request.getParameter("openId") : null,
                request);
    }

    public ResultMessage<Object> launchStructured(
            String orderType,
            String sn,
            String clientType,
            String paymentMethodRaw,
            String returnUrl,
            String explicitOpenId,
            HttpServletRequest request) {
        PaymentMethod method = PaymentMethod.parse(paymentMethodRaw)
                .orElseThrow(() -> new ServiceException(ResultCode.PAY_NOT_SUPPORT));
        PaymentTerminal terminal = PaymentTerminal.resolve(clientType);

        if (CashierEnum.PAID_MEMBER.name().equalsIgnoreCase(orderType)
                && !PAID_MEMBER_ALLOWED_METHODS.contains(method.name())) {
            throw new ServiceException(ResultCode.PAY_NOT_SUPPORT);
        }

        PayParam payParam = new PayParam();
        payParam.setOrderType(orderType);
        payParam.setSn(sn);
        payParam.setClientType(terminal.name());

        CashierParam cashierParam = resolveCashierParam(payParam);
        String effectiveOrderType = payParam.getOrderType();
        String effectiveSn = payParam.getSn();
        if (cashierParam.getPrice() == null || cashierParam.getPrice() <= 0) {
            throw new ServiceException(ResultCode.PAY_UN_WANTED);
        }
        long amountFen = BigDecimal.valueOf(cashierParam.getPrice())
                .movePointRight(2)
                .setScale(0, RoundingMode.HALF_UP)
                .longValueExact();

        List<String> orderSns = parseOrderSns(cashierParam.getOrderSns(), effectiveSn);
        String memberId = currentMemberId(orderSns);
        String openId = resolveOpenIdIfNeeded(terminal, method, memberId, explicitOpenId);
        String clientIp = resolveClientIp(request);
        String notifyBaseUrl = resolveServerBaseUrl(request);

        LaunchPaymentResult result = coordinator.launch(new LaunchPaymentCommand(
                effectiveOrderType,
                effectiveSn,
                orderSns,
                memberId,
                terminal,
                method,
                isWalletFeatureEnabled() && !CashierEnum.RECHARGE.name().equalsIgnoreCase(effectiveOrderType),
                amountFen,
                cashierParam.getDetail(),
                clientIp,
                notifyBaseUrl,
                returnUrl,
                openId));

        return ResultUtil.data(result);
    }

    @Override
    public void handleChannelNotify(String channelCode, HttpServletRequest request, HttpServletResponse response) {
        byte[] rawBody;
        try {
            rawBody = request.getInputStream().readAllBytes();
        } catch (IOException e) {
            writeAck(response, NotifyHttpAck.jsonUnauthorized("{\"code\":\"FAIL\",\"message\":\"读取请求体失败\"}"));
            return;
        }
        Map<String, String> headers = extractHeaders(request);
        Map<String, String> params = extractParams(request);
        String remoteIp = resolveClientIp(request);

        NotifyHttpAck ack = coordinator.handleNotify(channelCode, new RawNotifyRequest(rawBody, headers, params, remoteIp));
        writeAck(response, ack);
    }

    @Override
    public boolean tryOriginalRefund(RefundLog refundLog) {
        if (refundLog == null || refundLog.getOrderSn() == null || refundLog.getOrderSn().isBlank()) {
            return false;
        }
        Optional<PaymentAttemptRecord> winnerOpt = coordinator.findSettledWinnerByOrderSn(refundLog.getOrderSn());
        if (winnerOpt.isEmpty()) {
            return false;
        }

        long refundFen = BigDecimal.valueOf(refundLog.getTotalAmount() == null ? 0D : refundLog.getTotalAmount())
                .movePointRight(2)
                .setScale(0, RoundingMode.HALF_UP)
                .longValueExact();

        Long refundCaseId = parseRefundCaseId(refundLog.getAfterSaleNo());
        OriginalRefundOutcome outcome = coordinator.refundOriginal(new OriginalRefundCommand(
                refundLog.getOrderSn(),
                refundCaseId,
                refundLog.getAfterSaleNo(),
                refundLog.getOutOrderNo(),
                refundFen,
                refundLog.getRefundReason(),
                "127.0.0.1"));

        if (!outcome.handledByAttempt()) {
            return false;
        }

        if (outcome.status() == PaymentRefundStatus.SUCCEEDED) {
            refundLog.setIsRefund(true);
            refundLog.setReceivableNo(outcome.channelRefundNo() != null ? outcome.channelRefundNo() : outcome.refundAttemptNo());
            refundLogService.save(refundLog);
            return true;
        }
        if (outcome.status() == PaymentRefundStatus.PENDING) {
            refundLog.setIsRefund(false);
            refundLog.setReceivableNo(outcome.channelRefundNo());
            refundLogService.save(refundLog);
            return true;
        }

        refundLog.setIsRefund(false);
        refundLog.setErrorMessage(outcome.errorMessage());
        refundLogService.save(refundLog);
        throw new UserFacingException("原路退款失败：" + (outcome.errorMessage() == null ? "收单网关拒绝" : outcome.errorMessage()));
    }

    @Override
    public Optional<Boolean> checkAndCloseBeforeCancel(Order unpaidOrder) {
        if (unpaidOrder == null || unpaidOrder.getSn() == null) {
            return Optional.empty();
        }
        CancelCheckOutcome outcome = coordinator.checkAndCloseBeforeOrderCancel(unpaidOrder.getSn());
        return switch (outcome) {
            case NO_ATTEMPTS -> Optional.empty();
            case COMPENSATED_PAID -> Optional.of(true);
            case CLOSED_AND_SAFE_TO_CANCEL -> Optional.of(false);
        };
    }

    @Override
    public Optional<WechatShippingOverride> resolveWechatShippingOverride(String orderSn) {
        if (orderSn == null || orderSn.isBlank()) {
            return Optional.empty();
        }
        Optional<PaymentAttemptRecord> winnerOpt = coordinator.findSettledWinnerByOrderSn(orderSn);
        if (winnerOpt.isEmpty()) {
            return Optional.empty();
        }
        PaymentAttemptRecord winner = winnerOpt.get();
        boolean aggregate = !BuiltInChannels.WECHAT_DIRECT.equalsIgnoreCase(winner.channelCode())
                && !BuiltInChannels.WALLET.equalsIgnoreCase(winner.channelCode());
        String wxTxId = winner.accTradeNo() != null && !winner.accTradeNo().isBlank()
                ? winner.accTradeNo()
                : (!aggregate ? winner.channelTradeNo() : null);
        String mpAppId = winner.subAppId();
        if (mpAppId == null || mpAppId.isBlank()) {
            mpAppId = environment != null ? environment.getProperty("liroam.wechat.mp.app-id") : null;
        }
        return Optional.of(new WechatShippingOverride(wxTxId, mpAppId, aggregate));
    }

    private CashierParam resolveCashierParam(PayParam payParam) {
        CashierParam direct = tryResolveCashierParam(payParam);
        if (direct != null) {
            return direct;
        }
        if (CashierEnum.TRADE.name().equalsIgnoreCase(payParam.getOrderType())
                && orderService != null
                && payParam.getSn() != null) {
            Order matchedOrder = orderService.getBySn(payParam.getSn());
            if (matchedOrder != null) {
                if (matchedOrder.getTradeSn() != null
                        && !matchedOrder.getTradeSn().isBlank()
                        && !matchedOrder.getTradeSn().equals(payParam.getSn())) {
                    payParam.setSn(matchedOrder.getTradeSn().trim());
                    CashierParam byTrade = tryResolveCashierParam(payParam);
                    if (byTrade != null) {
                        return byTrade;
                    }
                }
                payParam.setOrderType(CashierEnum.ORDER.name());
                payParam.setSn(matchedOrder.getSn());
                CashierParam byOrder = tryResolveCashierParam(payParam);
                if (byOrder != null) {
                    return byOrder;
                }
            }
        }
        throw new ServiceException(ResultCode.PAY_CASHIER_ERROR);
    }

    private CashierParam tryResolveCashierParam(PayParam payParam) {
        for (CashierExecute execute : cashierExecutes) {
            try {
                CashierParam param = execute.getPaymentParams(payParam);
                if (param != null) {
                    return param;
                }
            } catch (NullPointerException ignored) {
                // TradeCashier 在传入子订单号查无 Trade 时可能触发空指针，交由上层检查子订单兜底
            }
        }
        return null;
    }

    private boolean isWalletFeatureEnabled() {
        if (shellFeatures == null) {
            return true;
        }
        try {
            return !shellFeatures.closed().featureKeys().contains(FEATURE_DEPOSIT);
        } catch (RuntimeException e) {
            return true;
        }
    }

    private String currentMemberId(List<String> orderSns) {
        AuthUser user = UserContext.getCurrentUser();
        if (user != null && user.getId() != null) {
            return user.getId();
        }
        if (orderService != null && !orderSns.isEmpty()) {
            Order o = orderService.getBySn(orderSns.getFirst());
            if (o != null && o.getMemberId() != null) {
                return o.getMemberId();
            }
        }
        return null;
    }

    private String resolveOpenIdIfNeeded(PaymentTerminal terminal, PaymentMethod method, String memberId, String explicitOpenId) {
        if (explicitOpenId != null && !explicitOpenId.isBlank()) {
            return explicitOpenId.trim();
        }
        if (method != PaymentMethod.WECHAT || connectService == null || memberId == null) {
            return null;
        }
        SourceEnum source = terminal == PaymentTerminal.WECHAT_MP
                ? SourceEnum.WECHAT_MP_OPEN_ID
                : (terminal == PaymentTerminal.WECHAT_H5 ? SourceEnum.WECHAT_OFFIACCOUNT_OPEN_ID : null);
        if (source == null) {
            return null;
        }
        try {
            Connect connect = connectService.queryConnect(
                    ConnectQueryDTO.builder().userId(memberId).unionType(source.name()).build());
            return connect != null ? connect.getUnionId() : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static List<String> parseOrderSns(String rawOrderSns, String fallbackSn) {
        if (rawOrderSns == null || rawOrderSns.isBlank()) {
            return List.of(fallbackSn);
        }
        List<String> parsed = Arrays.stream(rawOrderSns.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList();
        return parsed.isEmpty() ? List.of(fallbackSn) : parsed;
    }

    private static Long parseRefundCaseId(String afterSaleNo) {
        if (afterSaleNo != null && afterSaleNo.startsWith("LRF")) {
            try {
                return Long.parseLong(afterSaleNo.substring(3));
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private static String resolveClientIp(HttpServletRequest request) {
        if (request == null) {
            return "127.0.0.1";
        }
        try {
            String ip = IpKit.getRealIp(request);
            return ip == null || ip.isBlank() ? "127.0.0.1" : ip;
        } catch (RuntimeException e) {
            return request.getRemoteAddr() != null ? request.getRemoteAddr() : "127.0.0.1";
        }
    }

    private static String resolveServerBaseUrl(HttpServletRequest request) {
        if (request == null || request.getServerName() == null || request.getServerName().isBlank()) {
            return null;
        }
        String scheme = request.getScheme() != null ? request.getScheme() : "https";
        int port = request.getServerPort();
        boolean defaultPort = ("http".equalsIgnoreCase(scheme) && port == 80)
                || ("https".equalsIgnoreCase(scheme) && port == 443)
                || port <= 0;
        return scheme + "://" + request.getServerName() + (defaultPort ? "" : ":" + port) + request.getContextPath();
    }

    private static Map<String, String> extractHeaders(HttpServletRequest request) {
        Map<String, String> headers = new LinkedHashMap<>();
        if (request == null) {
            return headers;
        }
        Enumeration<String> names = request.getHeaderNames();
        while (names != null && names.hasMoreElements()) {
            String name = names.nextElement();
            headers.put(name, request.getHeader(name));
        }
        return headers;
    }

    private static Map<String, String> extractParams(HttpServletRequest request) {
        Map<String, String> params = new LinkedHashMap<>();
        if (request == null || request.getParameterMap() == null) {
            return params;
        }
        request.getParameterMap().forEach((k, v) -> {
            if (v != null && v.length > 0) {
                params.put(k, v[0]);
            }
        });
        return params;
    }

    private static void writeAck(HttpServletResponse response, NotifyHttpAck ack) {
        if (response == null || ack == null) {
            return;
        }
        response.setStatus(ack.httpStatus());
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType(ack.contentType());
        try {
            response.getWriter().write(ack.body() == null ? "" : ack.body());
            response.getWriter().flush();
        } catch (IOException ignored) {
        }
    }
}
