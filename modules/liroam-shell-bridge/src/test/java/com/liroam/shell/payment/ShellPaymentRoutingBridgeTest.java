package com.liroam.shell.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.math.BigInteger;
import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.Signature;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import javax.sql.DataSource;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;

import com.alibaba.fastjson2.JSON;
import com.liroam.common.audit.AuditLog;
import com.liroam.common.crypto.SensitiveCipher;
import com.liroam.common.testing.ItDatabase;
import com.liroam.common.testing.TestKeys;
import com.liroam.common.web.CurrentActor;
import com.liroam.common.web.UserFacingException;
import com.liroam.payment.PaymentActionType;
import com.liroam.payment.PaymentChannelAdapter;
import com.liroam.payment.PaymentChannelRegistry;
import com.liroam.payment.PaymentChannelStore;
import com.liroam.payment.PaymentCoordinator;
import com.liroam.payment.PaymentCoordinator.AttemptStatusView;
import com.liroam.payment.PaymentCoordinator.LaunchPaymentResult;
import com.liroam.payment.PaymentRoutingService;
import com.liroam.payment.PaymentRoutingService.RouteUpdateItem;
import com.liroam.payment.adapter.lakala.LakalaPaymentChannelAdapter;
import com.liroam.payment.mock.MockPaymentChannelAdapter;
import com.liroam.schema.LiroamMigrations;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import cn.lili.common.vo.ResultMessage;
import cn.lili.modules.connect.entity.Connect;
import cn.lili.modules.connect.service.ConnectService;
import cn.lili.modules.order.aftersale.entity.dos.AfterSale;
import cn.lili.modules.order.order.entity.dos.Order;
import cn.lili.modules.order.order.entity.enums.OrderStatusEnum;
import cn.lili.modules.order.order.entity.enums.PayStatusEnum;
import cn.lili.modules.order.order.service.OrderService;
import cn.lili.modules.order.order.service.StoreFlowService;
import cn.lili.modules.payment.entity.RefundLog;
import cn.lili.modules.payment.entity.enums.CashierEnum;
import cn.lili.modules.payment.entity.enums.PaymentClientEnum;
import cn.lili.modules.payment.entity.enums.PaymentMethodEnum;
import cn.lili.modules.payment.kit.CashierSupport;
import cn.lili.modules.payment.kit.PaymentTransferSupport;
import cn.lili.modules.payment.kit.RefundSupport;
import cn.lili.modules.payment.kit.dto.PayParam;
import cn.lili.modules.payment.kit.params.CashierExecute;
import cn.lili.modules.payment.kit.params.dto.CashierParam;
import cn.lili.modules.payment.kit.plugin.alipay.AliPayPlugin;
import cn.lili.modules.payment.kit.plugin.wallet.WalletPlugin;
import cn.lili.modules.payment.kit.plugin.wechat.WechatPlugin;
import cn.lili.modules.payment.service.PaymentService;
import cn.lili.modules.payment.service.RefundLogService;
import cn.lili.modules.promotion.service.GiftCardCashService;
import cn.lili.modules.system.entity.dos.Setting;
import cn.lili.modules.system.entity.enums.SettingEnum;
import cn.lili.modules.system.service.SettingService;
import cn.lili.modules.wallet.service.MemberWalletService;
import cn.lili.modules.wechat.entity.dos.WechatOrderSync;
import cn.lili.modules.wechat.entity.dos.WechatOrderSyncLog;
import cn.lili.modules.wechat.service.WechatOrderSyncJournal;
import cn.lili.modules.wechat.serviceimpl.WechatMPServiceImpl;
import cn.lili.modules.wechat.support.WechatOrderShippingBuilder;
import cn.lili.modules.wechat.util.WechatAccessTokenUtil;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class ShellPaymentRoutingBridgeTest {

    private static DataSource dataSource;
    private static KeyPair merchantKeyPair;
    private static String merchantKeyPem;
    private static KeyPair gatewayKeyPair;
    private static String gatewayCertPem;

    private final JsonMapper json = JsonMapper.builder().build();
    private final Clock clock = Clock.fixed(Instant.parse("2026-11-30T09:30:00Z"), ZoneOffset.UTC);

    private HttpServer lakalaStub;
    private String lakalaBaseUrl;
    private final AtomicReference<String> lastLakalaPath = new AtomicReference<>();
    private final AtomicReference<JsonNode> lastLakalaReqData = new AtomicReference<>();
    private volatile String nextLakalaRespBody;

    private JdbcClient jdbc;
    private OrderService orderService;
    private PaymentService paymentService;
    private RefundLogService refundLogService;
    private WechatPlugin wechatPlugin;
    private AliPayPlugin aliPayPlugin;
    private WalletPlugin walletPlugin;
    private SettingService settingService;
    private ConnectService connectService;

    private PaymentChannelStore channelStore;
    private PaymentRoutingService routingService;
    private PaymentCoordinator coordinator;
    private ShellPaymentRoutingDelegate delegate;
    private BuyerCashierRoutingController buyerController;
    private ManagerPaymentRoutingController managerController;

    private final Map<String, Order> inMemoryOrders = new LinkedHashMap<>();

    @BeforeAll
    static void initDbAndKeys() throws Exception {
        dataSource = ItDatabase.fresh("shell_payment_bridge");
        LiroamMigrations.migrate(dataSource);
        KeyPairGenerator kpg = KeyPairGenerator.getInstance("RSA");
        kpg.initialize(2048);
        merchantKeyPair = kpg.generateKeyPair();
        merchantKeyPem = toPkcs8Pem(merchantKeyPair.getPrivate());
        gatewayKeyPair = kpg.generateKeyPair();
        gatewayCertPem = buildSelfSignedCertPem(gatewayKeyPair, new BigInteger("300003", 16), "LKL-GW-BRIDGE-TEST");
    }

    @BeforeEach
    void setUp() throws IOException {
        lakalaStub = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        lakalaStub.createContext("/", this::handleLakalaStub);
        lakalaStub.start();
        lakalaBaseUrl = "http://127.0.0.1:" + lakalaStub.getAddress().getPort();

        jdbc = JdbcClient.create(dataSource);
        jdbc.sql("DELETE FROM lr_payment_refund_attempt").update();
        jdbc.sql("DELETE FROM lr_payment_attempt").update();

        TransactionTemplate tx = new TransactionTemplate(new DataSourceTransactionManager(dataSource));
        String b64Key = Base64.getEncoder().encodeToString("0123456789abcdef0123456789abcdef".getBytes(StandardCharsets.UTF_8));
        SensitiveCipher cipher = SensitiveCipher.fromEnvironment(Map.of(
                "LIROAM_DATA_KEY_V1", b64Key,
                "LIROAM_DATA_HASH_KEY", b64Key)::get);
        AuditLog audit = new AuditLog(jdbc);

        orderService = mock(OrderService.class);
        when(orderService.getBySn(anyString())).thenAnswer(inv -> inMemoryOrders.get(inv.getArgument(0)));
        paymentService = mock(PaymentService.class);
        org.mockito.Mockito.doAnswer(inv -> {
            cn.lili.modules.payment.kit.dto.PaymentSuccessParams p = inv.getArgument(0);
            Order o = inMemoryOrders.get(p.getPayParam().getSn());
            if (o != null && OrderStatusEnum.UNPAID.name().equals(o.getOrderStatus())) {
                o.setOrderStatus(OrderStatusEnum.PAID.name());
                o.setPayStatus(PayStatusEnum.PAID.name());
                o.setPaymentMethod(p.getPaymentMethod());
                o.setReceivableNo(p.getReceivableNo());
                o.setPaymentTime(new Date());
            }
            return null;
        }).when(paymentService).success(any());

        refundLogService = mock(RefundLogService.class);
        wechatPlugin = mock(WechatPlugin.class);
        aliPayPlugin = mock(AliPayPlugin.class);
        walletPlugin = mock(WalletPlugin.class);
        settingService = mock(SettingService.class);
        connectService = mock(ConnectService.class);

        Setting orderSetting = new Setting();
        orderSetting.setSettingValue("{\"autoCancel\":15}");
        when(settingService.get(SettingEnum.ORDER_SETTING.name())).thenReturn(orderSetting);

        List<PaymentChannelAdapter> adapters = List.of(
                new LakalaPaymentChannelAdapter(json, HttpClient.newHttpClient(), clock),
                new WechatDirectChannelAdapter(wechatPlugin, settingService),
                new AlipayDirectChannelAdapter(aliPayPlugin, settingService),
                new WalletChannelAdapter(walletPlugin),
                new MockPaymentChannelAdapter(json)
        );
        PaymentChannelRegistry registry = new PaymentChannelRegistry(adapters);
        channelStore = new PaymentChannelStore(jdbc, tx, cipher, registry, List.of(), json, clock);
        channelStore.ensureRegisteredChannels();

        MockEnvironment env = new MockEnvironment();
        env.setActiveProfiles("dev");
        env.setProperty("liroam.wechat.mp.app-id", "wx_mp_app_test_01");

        routingService = new PaymentRoutingService(jdbc, tx, registry, channelStore, audit, env, clock);
        ShellOrderSettlementAdapter settlementPort = new ShellOrderSettlementAdapter(orderService, paymentService);
        coordinator = new PaymentCoordinator(jdbc, tx, registry, channelStore, routingService, settlementPort, audit, json, clock);

        CashierExecute orderCashier = mock(CashierExecute.class);
        when(orderCashier.cashierEnum()).thenReturn(CashierEnum.ORDER);
        when(orderCashier.getPaymentParams(any())).thenAnswer(inv -> {
            PayParam pp = inv.getArgument(0);
            Order o = inMemoryOrders.get(pp.getSn());
            if (o == null) {
                return null;
            }
            CashierParam cp = new CashierParam();
            cp.setPrice(o.getFlowPrice());
            cp.setTitle("轻游漫游订单");
            cp.setDetail("亚洲 7 天流量包");
            cp.setOrderSns(o.getSn());
            cp.setCreateTime(new Date());
            return cp;
        });

        delegate = new ShellPaymentRoutingDelegate(
                routingService, coordinator, List.of(orderCashier),
                orderService, refundLogService, connectService, null, env);

        CurrentActor managerActor = new CurrentActor() {
            @Override
            public String requireOperator() {
                return "manager:admin";
            }

            @Override
            public String requireMemberId() {
                return "M_01";
            }
        };
        buyerController = new BuyerCashierRoutingController(delegate, coordinator);
        managerController = new ManagerPaymentRoutingController(managerActor, channelStore, routingService, coordinator);

        // Configure & enable LAKALA channel via managerController
        managerController.updateChannel("LAKALA", new ManagerPaymentRoutingController.UpdateChannelRequest(
                true,
                Map.of(
                        "baseUrl", lakalaBaseUrl,
                        "appId", "OP_BRIDGE_001",
                        "serialNo", "SER_BRIDGE_01",
                        "merchantNo", "822999000000001",
                        "termNo", "D9000001",
                        "notifyUrl", "https://api.liroam.test/buyer/payment/cashierCallback/notify/LAKALA"
                ),
                Map.of(
                        "privateKeyPem", merchantKeyPem,
                        "gatewayCertPems", gatewayCertPem
                )
        ));
    }

    @AfterEach
    void tearDown() {
        inMemoryOrders.clear();
        if (lakalaStub != null) {
            lakalaStub.stop(0);
        }
    }

    @Test
    void managerRoutesSwitchBuyerCashierMethodsWithoutExposingChannelBrandAndWechatMpBlocksAlipayUnionpay() {
        // Probe LAKALA via manager endpoint
        nextLakalaRespBody = "{\"code\":\"BBS11105\",\"msg\":\"原交易不存在\"}";
        var probeRes = managerController.probeChannel("LAKALA");
        assertThat(probeRes.result().ready()).isTrue();

        // Attempting to enable ALIPAY on WECHAT_MP must fail compliance check
        assertThatThrownBy(() -> managerController.saveRoutes(new ManagerPaymentRoutingController.SaveRoutesRequest(List.of(
                new RouteUpdateItem("WECHAT_MP", "ALIPAY", "LAKALA", true, 20)
        )))).isInstanceOf(UserFacingException.class);

        // Switch PC WECHAT + ALIPAY + UNIONPAY and WECHAT_MP WECHAT to LAKALA
        managerController.saveRoutes(new ManagerPaymentRoutingController.SaveRoutesRequest(List.of(
                new RouteUpdateItem("PC", "WECHAT", "LAKALA", true, 10),
                new RouteUpdateItem("PC", "ALIPAY", "LAKALA", true, 20),
                new RouteUpdateItem("PC", "UNIONPAY", "LAKALA", true, 30),
                new RouteUpdateItem("PC", "WALLET", "WALLET", true, 40),
                new RouteUpdateItem("WECHAT_MP", "WECHAT", "LAKALA", true, 10),
                new RouteUpdateItem("WECHAT_MP", "WALLET", "WALLET", true, 40)
        )));

        Order o1 = newUnpaidOrder("O_BRIDGE_01", 88.00, "PC");
        inMemoryOrders.put(o1.getSn(), o1);

        CashierExecute orderCashier = mock(CashierExecute.class);
        when(orderCashier.getPaymentParams(any())).thenAnswer(inv -> {
            CashierParam cp = new CashierParam();
            cp.setPrice(88.00);
            cp.setTitle("测试订单");
            cp.setDetail("测试商品");
            cp.setOrderSns("O_BRIDGE_01");
            cp.setCreateTime(new Date());
            return cp;
        });
        CashierSupport cashierSupport = new CashierSupport(
                mock(PaymentTransferSupport.class), List.of(orderCashier), mock(MemberWalletService.class), settingService);
        cashierSupport.setRoutingDelegate(delegate);

        PayParam pcParam = new PayParam();
        pcParam.setOrderType("ORDER");
        pcParam.setSn("O_BRIDGE_01");
        pcParam.setClientType("PC");
        CashierParam pcCashier = cashierSupport.cashierParam(pcParam);
        assertThat(pcCashier.getSupport()).containsExactly("WECHAT", "ALIPAY", "UNIONPAY", "WALLET");
        String serializedPc = json.writeValueAsString(pcCashier);
        assertThat(serializedPc.toLowerCase()).doesNotContain("lakala");
        assertThat(serializedPc).doesNotContain("拉卡拉");

        PayParam mpParam = new PayParam();
        mpParam.setOrderType("ORDER");
        mpParam.setSn("O_BRIDGE_01");
        mpParam.setClientType("WECHAT_MP");
        CashierParam mpCashier = cashierSupport.cashierParam(mpParam);
        assertThat(mpCashier.getSupport()).containsExactly("WECHAT", "WALLET");
        assertThat(mpCashier.getSupport()).doesNotContain("ALIPAY", "UNIONPAY");
    }

    @Test
    void endToEndLaunchRawNotifySettlementOriginalRefundLockingAndWechatMpShippingWithAccTradeNo() throws Exception {
        // Route WECHAT_MP -> LAKALA
        managerController.saveRoutes(new ManagerPaymentRoutingController.SaveRoutesRequest(List.of(
                new RouteUpdateItem("WECHAT_MP", "WECHAT", "LAKALA", true, 10)
        )));

        Order order = newUnpaidOrder("O_E2E_MP_01", 66.00, "WECHAT_MP");
        inMemoryOrders.put(order.getSn(), order);

        // 1. Launch on WECHAT_MP without subAppId -> returns mp_embedded (wx889424d565967811)
        nextLakalaRespBody = """
                {
                  "code": "000000",
                  "msg": "成功",
                  "resp_data": {
                    "out_order_no": "IGNORED",
                    "pay_order_no": "PAY_CNT_001",
                    "counter_url": "https://counter.test.local/pay?q=EMBED_999"
                  }
                }
                """;
        MockHttpServletRequest launchReq = new MockHttpServletRequest("POST", "/buyer/payment/cashier/launch");
        launchReq.setRemoteAddr("203.0.113.10");
        MockHttpServletResponse launchResp = new MockHttpServletResponse();

        ResultMessage<Object> launchRes = buyerController.launch(
                new BuyerCashierRoutingController.CashierLaunchRequest(
                        "ORDER", "O_E2E_MP_01", "WECHAT_MP", "WECHAT", "https://buyer.test/done", null),
                launchReq, launchResp);
        assertThat(launchRes.isSuccess()).isTrue();
        LaunchPaymentResult launchData = (LaunchPaymentResult) launchRes.getResult();
        assertThat(launchData.action()).isEqualTo(PaymentActionType.MP_EMBEDDED);
        assertThat(launchData.payload()).containsEntry("appId", "wx889424d565967811");
        String attemptNo = launchData.attemptNo();

        // 2. Raw async callback notify on /buyer/payment/cashierCallback/notify/LAKALA
        String notifyJson = "{\n  \"out_order_no\": \"" + attemptNo + "\",\n"
                + "  \"merchant_no\": \"822999000000001\",\n"
                + "  \"order_status\": \"2\",\n"
                + "  \"total_amount\": 6600,\n"
                + "  \"pay_order_no\": \"PAY_CNT_001\",\n"
                + "  \"order_trade_info\": {\n"
                + "    \"trade_no\": \"202611301100777888\",\n"
                + "    \"log_no\": \"66202611307788\",\n"
                + "    \"acc_trade_no\": \"4200002026113088889999\"\n"
                + "  }\n}";
        byte[] rawNotifyBytes = notifyJson.getBytes(StandardCharsets.UTF_8);
        String ts = String.valueOf(clock.instant().getEpochSecond());
        String nonce = "cbNonce123456";
        String sig = signNotify3Lines(gatewayKeyPair.getPrivate(), ts, nonce, rawNotifyBytes);

        MockHttpServletRequest notifyReq = new MockHttpServletRequest("POST", "/buyer/payment/cashierCallback/notify/LAKALA");
        notifyReq.setContent(rawNotifyBytes);
        notifyReq.addHeader("Authorization",
                "LKLAPI-SHA256withRSA timestamp=\"" + ts + "\",nonce_str=\"" + nonce + "\",signature=\"" + sig + "\"");
        MockHttpServletResponse notifyResp = new MockHttpServletResponse();

        // Pass through XssFilter first to verify raw bytes & headers are NOT mangled!
        new cn.lili.common.security.filter.XssFilter().doFilter(notifyReq, notifyResp,
                (filteredReq, filteredRes) -> buyerController.handleCallbackNotify(
                        "LAKALA", (jakarta.servlet.http.HttpServletRequest) filteredReq,
                        (jakarta.servlet.http.HttpServletResponse) filteredRes));

        assertThat(notifyResp.getStatus()).isEqualTo(200);
        assertThat(notifyResp.getContentAsString()).contains("\"code\":\"SUCCESS\"");
        assertThat(order.getPayStatus()).isEqualTo(PayStatusEnum.PAID.name());
        assertThat(order.getPaymentMethod()).isEqualTo("WECHAT");

        // Poll status endpoint confirms PAID
        ResultMessage<AttemptStatusView> statusRes = buyerController.pollAttemptStatus(attemptNo);
        assertThat(statusRes.getResult().paid()).isTrue();

        // 3. WechatMPServiceImpl virtual shipping upload uses acc_trade_no (4200002026113088889999) even WITHOUT direct mchId!
        AtomicReference<Map<String, ?>> uploadedPayload = new AtomicReference<>();
        WechatMPServiceImpl mpService = new WechatMPServiceImpl() {
            @Override
            protected com.alibaba.fastjson2.JSONObject doPostWithJson(String path, Map<String, ?> request) {
                if ("wxa/sec/order/is_trade_managed".equals(path)) {
                    return JSON.parseObject("{\"errcode\":0,\"is_trade_managed\":true}");
                }
                if ("wxa/sec/order/upload_shipping_info".equals(path)) {
                    uploadedPayload.set(request);
                    return JSON.parseObject("{\"errcode\":0}");
                }
                return JSON.parseObject("{\"errcode\":0}");
            }
        };
        mpService.setRoutingDelegate(delegate);
        SettingService emptyWxSetting = mock(SettingService.class); // No WECHAT_PAYMENT mchId configured!
        WechatOrderSyncJournal journal = mock(WechatOrderSyncJournal.class);
        WechatOrderShippingBuilder shippingBuilder = mock(WechatOrderShippingBuilder.class);
        RedissonClient redisson = mock(RedissonClient.class);
        RLock rLock = mock(RLock.class);
        when(redisson.getLock(anyString())).thenReturn(rLock);
        when(rLock.tryLock(0, -1, TimeUnit.SECONDS)).thenReturn(true);
        when(rLock.isHeldByCurrentThread()).thenReturn(true);
        Connect mpConnect = new Connect();
        mpConnect.setUnionId("oMpBuyerOpenId_01");
        when(connectService.queryConnect(any())).thenReturn(mpConnect);
        when(orderService.list(any(com.baomidou.mybatisplus.core.conditions.Wrapper.class))).thenReturn(List.of(order));
        WechatOrderSync sync = new WechatOrderSync();
        sync.setId("sync-1");
        sync.setTransactionId(order.getReceivableNo());
        sync.setStatus("PENDING");
        when(journal.ensure(order)).thenReturn(sync);
        WechatOrderSyncLog syncLog = new WechatOrderSyncLog();
        when(journal.begin(any(), any(), anyString(), any())).thenReturn(syncLog);
        when(shippingBuilder.build(any(), any())).thenReturn(new LinkedHashMap<>(Map.of(
                "logistics_type", 3,
                "delivery_mode", 1,
                "shipping_list", List.of(Map.of("item_desc", "虚拟流量包"))
        )));
        ReflectionTestUtils.setField(mpService, "settingService", emptyWxSetting);
        ReflectionTestUtils.setField(mpService, "orderService", orderService);
        ReflectionTestUtils.setField(mpService, "wechatAccessTokenUtil", mock(WechatAccessTokenUtil.class));
        ReflectionTestUtils.setField(mpService, "journal", journal);
        ReflectionTestUtils.setField(mpService, "shippingBuilder", shippingBuilder);
        ReflectionTestUtils.setField(mpService, "redissonClient", redisson);
        ReflectionTestUtils.setField(mpService, "connectService", connectService);

        mpService.uploadShippingInfo(order.getSn());
        assertThat(uploadedPayload.get()).isNotNull();
        @SuppressWarnings("unchecked")
        Map<String, Object> orderKey = (Map<String, Object>) uploadedPayload.get().get("order_key");
        assertThat(orderKey).containsEntry("order_number_type", 2)
                .containsEntry("transaction_id", "4200002026113088889999");

        // 4. Operator switches route back to WECHAT_DIRECT (after configuring WECHAT_PAYMENT)
        Setting wxSetting = new Setting();
        wxSetting.setSettingValue("{\"mchId\":\"19000001\",\"mpAppId\":\"wx_mp_app_test_01\",\"serialNumber\":\"S1\",\"apiv3Key\":\"k\",\"privateKey\":\"p\"}");
        when(settingService.get(SettingEnum.WECHAT_PAYMENT.name())).thenReturn(wxSetting);
        managerController.saveRoutes(new ManagerPaymentRoutingController.SaveRoutesRequest(List.of(
                new RouteUpdateItem("WECHAT_MP", "WECHAT", "WECHAT_DIRECT", true, 10)
        )));

        // 5. Refund historical order O_E2E_MP_01 -> MUST still refund via LAKALA (822999000000001 / D9000001 / 66202611307788), NEVER WechatPlugin!
        nextLakalaRespBody = """
                {
                  "code": "BBS00000",
                  "msg": "退款成功",
                  "resp_data": {
                    "trade_no": "202611309900777888",
                    "log_no": "66202611309999"
                  }
                }
                """;
        GiftCardCashService giftCardCash = mock(GiftCardCashService.class);
        when(giftCardCash.resolveChannelRefundAfterGiftCardForAfterSale(any())).thenReturn(java.math.BigDecimal.valueOf(66.00));
        RefundSupport refundSupport = new RefundSupport(mock(StoreFlowService.class), orderService, giftCardCash);
        refundSupport.setRoutingDelegate(delegate);

        AfterSale afterSale = new AfterSale();
        afterSale.setSn("AS_E2E_01");
        afterSale.setOrderSn(order.getSn());
        afterSale.setMemberId("M_01");
        afterSale.setReason("行程变更退款");
        refundSupport.refund(afterSale);

        verify(wechatPlugin, never()).refund(any());
        assertThat(lastLakalaPath.get()).isEqualTo("/api/v3/labs/relation/refund");
        assertThat(lastLakalaReqData.get().path("merchant_no").asText()).isEqualTo("822999000000001");
        assertThat(lastLakalaReqData.get().path("term_no").asText()).isEqualTo("D9000001");
        assertThat(lastLakalaReqData.get().path("origin_log_no").asText()).isEqualTo("66202611307788");
        verify(refundLogService).save( org.mockito.ArgumentMatchers.argThat((RefundLog rl) ->
                Boolean.TRUE.equals(rl.getIsRefund()) && "202611309900777888".equals(rl.getReceivableNo())));

        // 6. Manager Tab 3 read-only audit endpoints: /attempts and /refund-attempts
        var attemptsRes = managerController.listAttempts(order.getSn(), null, "LAKALA", "SUCCEEDED", 1, 50);
        assertThat(attemptsRes.success()).isTrue();
        assertThat(attemptsRes.result().total()).isEqualTo(1L);
        var attemptRow = attemptsRes.result().records().getFirst();
        assertThat(attemptRow.attemptNo()).isEqualTo(attemptNo);
        assertThat(attemptRow.orderSn()).isEqualTo(order.getSn());
        assertThat(attemptRow.tradeSn()).isEqualTo(order.getSn());
        assertThat(attemptRow.terminal()).isEqualTo("WECHAT_MP");
        assertThat(attemptRow.paymentMethod()).isEqualTo("WECHAT");
        assertThat(attemptRow.channelCode()).isEqualTo("LAKALA");
        assertThat(attemptRow.merchantNo()).isEqualTo("822999000000001");
        assertThat(attemptRow.termNo()).isEqualTo("D9000001");
        assertThat(attemptRow.channelTradeNo()).isEqualTo("202611301100777888");
        assertThat(attemptRow.channelLogNo()).isEqualTo("66202611307788");
        assertThat(attemptRow.status()).isEqualTo("SUCCEEDED");
        assertThat(attemptRow.createdAt()).isNotNull();

        String serializedAttempts = json.writeValueAsString(attemptsRes);
        assertThat(serializedAttempts)
                .doesNotContain("BEGIN PRIVATE KEY")
                .doesNotContain("paySign")
                .doesNotContain("launchPayload")
                .doesNotContain("secretCipher");

        assertThat(managerController.listAttempts(null, "NON_EXISTENT_TRADE", null, null, 1, 50).result().records())
                .isEmpty();

        var refundAttemptsRes = managerController.listRefundAttempts(order.getSn(), "AS_E2E_01", "LAKALA", "SUCCEEDED", 1, 50);
        assertThat(refundAttemptsRes.success()).isTrue();
        assertThat(refundAttemptsRes.result().total()).isEqualTo(1L);
        var refundRow = refundAttemptsRes.result().records().getFirst();
        assertThat(refundRow.orderSn()).isEqualTo(order.getSn());
        assertThat(refundRow.afterSaleSn()).isEqualTo("AS_E2E_01");
        assertThat(refundRow.originAttemptNo()).isEqualTo(attemptNo);
        assertThat(refundRow.channelCode()).isEqualTo("LAKALA");
        assertThat(refundRow.originLogNo()).isEqualTo("66202611307788");
        assertThat(refundRow.channelRefundNo()).isEqualTo("202611309900777888");
        assertThat(refundRow.status()).isEqualTo("SUCCEEDED");
    }

    @Test
    void wechatMpMockDirectCompletesForExperienceAccountWithoutOpenIdAndWechatMemberAndOrderSnFallback() {
        managerController.updateChannel("MOCK", new ManagerPaymentRoutingController.UpdateChannelRequest(
                true, Map.of(), Map.of()));
        managerController.saveRoutes(new ManagerPaymentRoutingController.SaveRoutesRequest(List.of(
                new RouteUpdateItem("WECHAT_MP", "WECHAT", "MOCK", true, 10)
        )));

        // 准备 TradeCashier + OrderCashier 组合（模拟真实线上：TradeCashier 仅认 T...，OrderCashier 认 O...）
        CashierExecute strictTradeCashier = mock(CashierExecute.class);
        when(strictTradeCashier.cashierEnum()).thenReturn(CashierEnum.TRADE);
        when(strictTradeCashier.getPaymentParams(any())).thenAnswer(inv -> {
            PayParam pp = inv.getArgument(0);
            if (!CashierEnum.TRADE.name().equals(pp.getOrderType())) {
                return null;
            }
            List<Order> matched = inMemoryOrders.values().stream()
                    .filter(o -> pp.getSn().equals(o.getTradeSn()))
                    .toList();
            if (matched.isEmpty()) {
                throw new NullPointerException("trade is null for sn=" + pp.getSn());
            }
            CashierParam cp = new CashierParam();
            cp.setPrice(matched.stream().mapToDouble(Order::getFlowPrice).sum());
            cp.setTitle("轻游漫游订单");
            cp.setDetail("日本 5 天 eSIM");
            cp.setOrderSns(String.join(", ", matched.stream().map(Order::getSn).toList()));
            cp.setCreateTime(new Date());
            return cp;
        });

        CashierExecute strictOrderCashier = mock(CashierExecute.class);
        when(strictOrderCashier.cashierEnum()).thenReturn(CashierEnum.ORDER);
        when(strictOrderCashier.getPaymentParams(any())).thenAnswer(inv -> {
            PayParam pp = inv.getArgument(0);
            if (!CashierEnum.ORDER.name().equals(pp.getOrderType())) {
                return null;
            }
            Order o = inMemoryOrders.get(pp.getSn());
            if (o == null) {
                return null;
            }
            CashierParam cp = new CashierParam();
            cp.setPrice(o.getFlowPrice());
            cp.setTitle("轻游漫游订单");
            cp.setDetail("原卡加包套餐");
            cp.setOrderSns(o.getSn());
            cp.setCreateTime(new Date());
            return cp;
        });

        org.mockito.Mockito.doAnswer(inv -> {
            cn.lili.modules.payment.kit.dto.PaymentSuccessParams p = inv.getArgument(0);
            String sn = p.getPayParam().getSn();
            String type = p.getPayParam().getOrderType();
            List<Order> targets = CashierEnum.TRADE.name().equals(type)
                    ? inMemoryOrders.values().stream().filter(o -> sn.equals(o.getTradeSn())).toList()
                    : (inMemoryOrders.containsKey(sn) ? List.of(inMemoryOrders.get(sn)) : List.of());
            for (Order o : targets) {
                if (OrderStatusEnum.UNPAID.name().equals(o.getOrderStatus())) {
                    o.setOrderStatus(OrderStatusEnum.PAID.name());
                    o.setPayStatus(PayStatusEnum.PAID.name());
                    o.setPaymentMethod(p.getPaymentMethod());
                    o.setReceivableNo(p.getReceivableNo());
                    o.setPaymentTime(new Date());
                }
            }
            return null;
        }).when(paymentService).success(any());

        MockEnvironment localEnv = new MockEnvironment();
        localEnv.setActiveProfiles("dev");
        ShellPaymentRoutingDelegate realisticDelegate = new ShellPaymentRoutingDelegate(
                routingService, coordinator, List.of(strictTradeCashier, strictOrderCashier),
                orderService, refundLogService, connectService, null, localEnv);
        BuyerCashierRoutingController realisticBuyerCtrl = new BuyerCashierRoutingController(realisticDelegate, coordinator);

        // 1) 体验账号（liroam_demo）：无 WECHAT_MP_OPEN_ID，发起 TRADE 预支付 -> HTTP 200 action=direct paid=true，当场结算！
        when(connectService.queryConnect(any())).thenReturn(null);
        Order demoOrder = newUnpaidOrder("O_MP_DEMO_01", 29.90, "WECHAT_MP");
        demoOrder.setTradeSn("T_MP_DEMO_01");
        demoOrder.setMemberId("M_01");
        inMemoryOrders.put(demoOrder.getSn(), demoOrder);

        MockHttpServletRequest req1 = new MockHttpServletRequest("POST", "/buyer/payment/cashier/launch");
        ResultMessage<Object> res1 = realisticBuyerCtrl.launch(
                new BuyerCashierRoutingController.CashierLaunchRequest(
                        "TRADE", "T_MP_DEMO_01", "WECHAT_MP", "WECHAT", null, null),
                req1, new MockHttpServletResponse());
        assertThat(res1.isSuccess()).isTrue();
        LaunchPaymentResult launch1 = (LaunchPaymentResult) res1.getResult();
        assertThat(launch1.action()).isEqualTo(PaymentActionType.DIRECT);
        assertThat(launch1.payload()).containsEntry("paid", true);
        assertThat(demoOrder.getPayStatus()).isEqualTo(PayStatusEnum.PAID.name());

        ResultMessage<AttemptStatusView> poll1 = realisticBuyerCtrl.pollAttemptStatus(launch1.attemptNo());
        assertThat(poll1.getResult().paid()).isTrue();
        assertThat(poll1.getResult().status()).isEqualTo("SUCCEEDED");
        assertThat(poll1.getResult().orderSns()).containsExactly("O_MP_DEMO_01");

        // 2) 微信登录会员（有 WECHAT_MP_OPEN_ID）发起加包/新购 -> 同样 200 direct 秒付成功
        Connect mpConn = new Connect();
        mpConn.setUnionId("oMpRealMember_01");
        when(connectService.queryConnect(any())).thenReturn(mpConn);
        Order wxOrder = newUnpaidOrder("O_MP_WX_02", 49.00, "WECHAT_MP");
        wxOrder.setTradeSn("T_MP_WX_02");
        wxOrder.setMemberId("M_01");
        inMemoryOrders.put(wxOrder.getSn(), wxOrder);

        ResultMessage<Object> res2 = realisticBuyerCtrl.launch(
                new BuyerCashierRoutingController.CashierLaunchRequest(
                        "TRADE", "T_MP_WX_02", "WECHAT_MP", "WECHAT", null, null),
                req1, new MockHttpServletResponse());
        LaunchPaymentResult launch2 = (LaunchPaymentResult) res2.getResult();
        assertThat(launch2.action()).isEqualTo(PaymentActionType.DIRECT);
        assertThat(wxOrder.getPayStatus()).isEqualTo(PayStatusEnum.PAID.name());

        // 3) 待付订单继续支付兜底：若订单无 tradeSn 且前端回退传了 orderSn 但 orderType='TRADE'，自动归一化为 ORDER 不抛 NPE
        Order orphanOrder = newUnpaidOrder("O_MP_ORPHAN_03", 19.90, "WECHAT_MP");
        orphanOrder.setTradeSn(null);
        orphanOrder.setMemberId("M_01");
        inMemoryOrders.put(orphanOrder.getSn(), orphanOrder);

        ResultMessage<Object> res3 = realisticBuyerCtrl.launch(
                new BuyerCashierRoutingController.CashierLaunchRequest(
                        "TRADE", "O_MP_ORPHAN_03", "WECHAT_MP", "WECHAT", null, null),
                req1, new MockHttpServletResponse());
        assertThat(res3.isSuccess()).isTrue();
        assertThat(orphanOrder.getPayStatus()).isEqualTo(PayStatusEnum.PAID.name());
    }

    @Test
    void wechatDirectOnWechatMpBlocksMissingMpAppIdAndMissingOpenIdInsteadOfSwallowing32005OrReturningEmptyPayload() {
        // 现场还原：WECHAT_PAYMENT 配了 mchId/nativeAppId/密钥，唯独 mpAppId 为空！
        Setting wxWithoutMpAppId = new Setting();
        wxWithoutMpAppId.setSettingValue(
                "{\"mchId\":\"16000001\",\"nativeAppId\":\"wx_native_01\",\"serialNumber\":\"S1\",\"apiKey3\":\"k\",\"apiclientKey\":\"p\"}");
        when(settingService.get(SettingEnum.WECHAT_PAYMENT.name())).thenReturn(wxWithoutMpAppId);
        managerController.updateChannel("WECHAT_DIRECT", new ManagerPaymentRoutingController.UpdateChannelRequest(
                true, Map.of(), Map.of()));

        // PC 有 nativeAppId 可以启用 WECHAT_DIRECT，但 WECHAT_MP 缺 mpAppId 必须拒绝启用！
        managerController.saveRoutes(new ManagerPaymentRoutingController.SaveRoutesRequest(List.of(
                new RouteUpdateItem("PC", "WECHAT", "WECHAT_DIRECT", true, 10)
        )));
        assertThatThrownBy(() -> managerController.saveRoutes(new ManagerPaymentRoutingController.SaveRoutesRequest(List.of(
                new RouteUpdateItem("WECHAT_MP", "WECHAT", "WECHAT_DIRECT", true, 10)
        ))))
                .isInstanceOf(UserFacingException.class)
                .hasMessageContaining("mpAppId");

        // 若数据库中已遗留 WECHAT_MP -> WECHAT_DIRECT 行（如初始迁移值），launch 必须给出明确 mpAppId 缺失提示，不进 WechatPlugin 抛 32005
        jdbc.sql("""
                INSERT INTO lr_payment_route (terminal, payment_method, channel_code, enabled, sort_order)
                VALUES ('WECHAT_MP', 'WECHAT', 'WECHAT_DIRECT', 1, 10)
                ON DUPLICATE KEY UPDATE channel_code = 'WECHAT_DIRECT', enabled = 1
                """).update();
        Order o1 = newUnpaidOrder("O_WX_NO_APPID", 29.90, "WECHAT_MP");
        inMemoryOrders.put(o1.getSn(), o1);

        assertThatThrownBy(() -> buyerController.launch(
                new BuyerCashierRoutingController.CashierLaunchRequest(
                        "ORDER", "O_WX_NO_APPID", "WECHAT_MP", "WECHAT", null, "oHasOpenId"),
                new MockHttpServletRequest("POST", "/buyer/payment/cashier/launch"),
                new MockHttpServletResponse()))
                .isInstanceOf(UserFacingException.class)
                .hasMessageContaining("mpAppId");
        verify(wechatPlugin, never()).mpPay(any(), any());

        // 补齐 mpAppId 后，若账号无 WECHAT_MP_OPEN_ID（如体验账号），launch 必须明确拒绝并记录 fail_reason，绝不静默返回空 payload {}
        Setting wxWithMpAppId = new Setting();
        wxWithMpAppId.setSettingValue(
                "{\"mchId\":\"16000001\",\"mpAppId\":\"wx_mp_test_01\",\"serialNumber\":\"S1\",\"apiKey3\":\"k\",\"apiclientKey\":\"p\"}");
        when(settingService.get(SettingEnum.WECHAT_PAYMENT.name())).thenReturn(wxWithMpAppId);
        when(connectService.queryConnect(any())).thenReturn(null);

        assertThatThrownBy(() -> buyerController.launch(
                new BuyerCashierRoutingController.CashierLaunchRequest(
                        "ORDER", "O_WX_NO_APPID", "WECHAT_MP", "WECHAT", null, null),
                new MockHttpServletRequest("POST", "/buyer/payment/cashier/launch"),
                new MockHttpServletResponse()))
                .isInstanceOf(UserFacingException.class)
                .hasMessageContaining("微信");

        String failReason = jdbc.sql("SELECT fail_reason FROM lr_payment_attempt WHERE li_order_sn = 'O_WX_NO_APPID' ORDER BY id DESC LIMIT 1")
                .query(String.class).single();
        assertThat(failReason).contains("微信");
    }

    private static Order newUnpaidOrder(String sn, double price, String clientType) {
        Order o = new Order();
        o.setSn(sn);
        o.setTradeSn(sn);
        o.setMemberId("M_01");
        o.setFlowPrice(price);
        o.setClientType(clientType);
        o.setOrderStatus(OrderStatusEnum.UNPAID.name());
        o.setPayStatus(PayStatusEnum.UNPAID.name());
        o.setOrderType("VIRTUAL");
        return o;
    }

    private void handleLakalaStub(HttpExchange exchange) throws IOException {
        try {
            String rawReq = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            lastLakalaPath.set(exchange.getRequestURI().getPath());
            lastLakalaReqData.set(json.readTree(rawReq).path("req_data"));

            byte[] respBytes = nextLakalaRespBody.getBytes(StandardCharsets.UTF_8);
            String ts = String.valueOf(clock.instant().getEpochSecond());
            String nonce = "stubNonce999";
            String sig = signSync5Lines(gatewayKeyPair.getPrivate(), "OP_BRIDGE_001", "300003", ts, nonce, respBytes);

            exchange.getResponseHeaders().set("Content-Type", "application/json; charset=UTF-8");
            exchange.getResponseHeaders().set("Lklapi-Appid", "OP_BRIDGE_001");
            exchange.getResponseHeaders().set("Lklapi-Serial", "300003");
            exchange.getResponseHeaders().set("Lklapi-Timestamp", ts);
            exchange.getResponseHeaders().set("Lklapi-Nonce", nonce);
            exchange.getResponseHeaders().set("Lklapi-Signature", sig);
            exchange.sendResponseHeaders(200, respBytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(respBytes);
            }
        } catch (Throwable t) {
            byte[] err = ("{\"code\":\"ERR\",\"msg\":\"" + t.getMessage() + "\"}").getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(500, err.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(err);
            }
        }
    }

    private static String signSync5Lines(PrivateKey key, String appId, String serial, String ts, String nonce, byte[] body) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        bos.write((appId + "\n" + serial + "\n" + ts + "\n" + nonce + "\n").getBytes(StandardCharsets.UTF_8));
        bos.write(body);
        bos.write('\n');
        Signature s = Signature.getInstance("SHA256withRSA");
        s.initSign(key);
        s.update(bos.toByteArray());
        return Base64.getEncoder().encodeToString(s.sign());
    }

    private static String signNotify3Lines(PrivateKey key, String ts, String nonce, byte[] body) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        bos.write((ts + "\n" + nonce + "\n").getBytes(StandardCharsets.UTF_8));
        bos.write(body);
        bos.write('\n');
        Signature s = Signature.getInstance("SHA256withRSA");
        s.initSign(key);
        s.update(bos.toByteArray());
        return Base64.getEncoder().encodeToString(s.sign());
    }

    private static String toPkcs8Pem(PrivateKey key) {
        String b64 = Base64.getMimeEncoder(64, "\n".getBytes(StandardCharsets.US_ASCII)).encodeToString(key.getEncoded());
        return "-----BEGIN PRIVATE KEY-----\n" + b64 + "\n-----END PRIVATE KEY-----\n";
    }

    private static String buildSelfSignedCertPem(KeyPair kp, BigInteger serial, String cn) throws Exception {
        byte[] alg = derSeq(derOid(new int[] {1, 2, 840, 113549, 1, 1, 11}), new byte[] {0x05, 0x00});
        byte[] name = derSeq(derSet(derSeq(derOid(new int[] {2, 5, 4, 3}), derTag(0x0C, cn.getBytes(StandardCharsets.UTF_8)))));
        byte[] val = derSeq(derTag(0x17, "250101000000Z".getBytes(StandardCharsets.US_ASCII)),
                derTag(0x17, "351231235959Z".getBytes(StandardCharsets.US_ASCII)));
        byte[] tbs = derSeq(derTag(0x02, serial.toByteArray()), alg, name, val, name, kp.getPublic().getEncoded());
        Signature sig = Signature.getInstance("SHA256withRSA");
        sig.initSign(kp.getPrivate());
        sig.update(tbs);
        ByteArrayOutputStream bit = new ByteArrayOutputStream();
        bit.write(0x00);
        bit.write(sig.sign());
        byte[] cert = derSeq(tbs, alg, derTag(0x03, bit.toByteArray()));
        return "-----BEGIN CERTIFICATE-----\n"
                + Base64.getMimeEncoder(64, "\n".getBytes(StandardCharsets.US_ASCII)).encodeToString(cert)
                + "\n-----END CERTIFICATE-----\n";
    }

    private static byte[] derSeq(byte[]... items) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        for (byte[] i : items) b.write(i);
        return derTag(0x30, b.toByteArray());
    }

    private static byte[] derSet(byte[]... items) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        for (byte[] i : items) b.write(i);
        return derTag(0x31, b.toByteArray());
    }

    private static byte[] derOid(int[] arc) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        b.write(arc[0] * 40 + arc[1]);
        for (int i = 2; i < arc.length; i++) {
            int v = arc[i];
            if (v >= 128) {
                int s = 28;
                while (s > 0 && ((v >> s) & 0x7F) == 0) s -= 7;
                while (s > 0) { b.write(((v >> s) & 0x7F) | 0x80); s -= 7; }
            }
            b.write(v & 0x7F);
        }
        return derTag(0x06, b.toByteArray());
    }

    private static byte[] derTag(int tag, byte[] body) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        b.write(tag);
        int len = body.length;
        if (len < 128) {
            b.write(len);
        } else {
            byte[] lb = BigInteger.valueOf(len).toByteArray();
            int off = lb[0] == 0 ? 1 : 0;
            int cnt = lb.length - off;
            b.write(0x80 | cnt);
            b.write(lb, off, cnt);
        }
        b.write(body);
        return b.toByteArray();
    }
}
