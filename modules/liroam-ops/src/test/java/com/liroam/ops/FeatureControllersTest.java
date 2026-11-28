package com.liroam.ops;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.Optional;
import java.util.Set;

import javax.sql.DataSource;

import org.hamcrest.Matchers;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.EncodedResource;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.support.TransactionTemplate;

import com.liroam.common.audit.AuditLog;
import com.liroam.common.web.CurrentActor;
import com.liroam.common.web.LiroamApiExceptionHandler;
import com.liroam.common.web.UserFacingException;
import com.liroam.ops.feature.ShellFeatures;
import com.liroam.ops.web.BuyerFeatureController;
import com.liroam.ops.web.BuyerFeatureGate;
import com.liroam.ops.web.ManagerFeatureController;
import com.liroam.schema.testing.ItSchema;

/** 功能开关的 HTTP 形状：后台列表与切换、买家匿名读已关清单、buyer API 拦截返回 HTTP 200 + code 91001 的壳同款包。 */
class FeatureControllersTest {

    static final class FakeActor implements CurrentActor {

        volatile String operator;

        @Override
        public String requireMemberId() {
            throw new UserFacingException("请先登录");
        }

        @Override
        public String requireOperator() {
            if (operator == null) {
                throw new UserFacingException("请先登录");
            }
            return operator;
        }
    }

    private static DataSource ds;
    private static JdbcClient jdbc;
    private final FakeActor actor = new FakeActor();
    private MockMvc manager;
    private MockMvc buyer;

    @BeforeAll
    static void migrate() {
        ds = ItSchema.migrated("ops_feature_web");
        jdbc = JdbcClient.create(ds);
    }

    @BeforeEach
    void reset() throws Exception {
        jdbc.sql("DELETE FROM lr_shell_feature").update();
        try (var connection = ds.getConnection()) {
            ScriptUtils.executeSqlScript(connection,
                    new EncodedResource(new ClassPathResource("db/migration/liroam/R__liroam_shell_features.sql"), StandardCharsets.UTF_8));
        }
        actor.operator = "manager:admin";
        ShellFeatures features = new ShellFeatures(jdbc, new TransactionTemplate(new DataSourceTransactionManager(ds)), new AuditLog(jdbc),
                Optional.empty(), Optional.of(skuId -> "sku-seckill".equals(skuId) ? Set.of("SECKILL") : Set.of()), Clock.systemUTC(), Duration.ZERO);
        manager = MockMvcBuilders.standaloneSetup(new ManagerFeatureController(actor, features)).setControllerAdvice(new LiroamApiExceptionHandler())
                .build();
        buyer = MockMvcBuilders.standaloneSetup(new BuyerFeatureController(features), new Probe()).addFilters(new BuyerFeatureGate(features))
                .setControllerAdvice(new LiroamApiExceptionHandler()).build();
    }

    @org.springframework.web.bind.annotation.RestController
    static class Probe {

        @org.springframework.web.bind.annotation.PostMapping({ "/buyer/trade/recharge", "/buyer/order/complainable", "/buyer/trade/carts" })
        String hit() {
            return "reached";
        }

        @org.springframework.web.bind.annotation.GetMapping("/buyer/trade/carts/checked")
        String checked(@org.springframework.web.bind.annotation.RequestParam String way) {
            return "reached " + way;
        }

        @org.springframework.web.bind.annotation.PostMapping("/buyer/trade/carts/create/trade")
        String trade(@org.springframework.web.bind.annotation.RequestBody String body) {
            return "reached " + body;
        }
    }

    @Test
    void managerListsAndSwitchesFeatures() throws Exception {
        manager.perform(get("/manager/liroam/features")).andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.result[?(@.featureKey == 'deposit')].enabled").value(Matchers.contains(false)))
                .andExpect(jsonPath("$.result[?(@.featureKey == 'deposit')].bindings.buyerApis").value(Matchers.contains(2)));

        manager.perform(put("/manager/liroam/features").contentType(MediaType.APPLICATION_JSON).content("{\"featureKey\":\"deposit\",\"enabled\":true}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true)).andExpect(jsonPath("$.result.enabled").value(true));

        manager.perform(put("/manager/liroam/features").contentType(MediaType.APPLICATION_JSON).content("{\"featureKey\":\"deposit\"}"))
                .andExpect(jsonPath("$.success").value(false)).andExpect(jsonPath("$.message").value("请选择功能并给出开或关"));
        manager.perform(put("/manager/liroam/features").contentType(MediaType.APPLICATION_JSON).content("{\"featureKey\":\"nope\",\"enabled\":true}"))
                .andExpect(jsonPath("$.success").value(false)).andExpect(jsonPath("$.message").value("没有这个功能开关"));

        actor.operator = null;
        manager.perform(get("/manager/liroam/features")).andExpect(jsonPath("$.success").value(false)).andExpect(jsonPath("$.message").value("请先登录"));
    }

    @Test
    void buyerReadsClosedFeaturesAndBlockedApisGetFeatureDisabledCode() throws Exception {
        buyer.perform(get("/buyer/liroam/features")).andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.result.featureKeys", Matchers.hasItem("deposit")))
                .andExpect(jsonPath("$.result.buyerRoutes", Matchers.hasItem("MoneyManagement")));

        buyer.perform(post("/buyer/trade/recharge")).andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON)).andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.code").value(91001)).andExpect(jsonPath("$.message").value("该功能暂未开放"))
                .andExpect(jsonPath("$.timestamp").isNumber()).andExpect(jsonPath("$.result").doesNotExist());
        buyer.perform(post("/buyer/order/complainable")).andExpect(content().string("reached"));

        jdbc.sql("UPDATE lr_shell_feature SET enabled = 1 WHERE feature_key = 'deposit'").update();
        buyer.perform(post("/buyer/trade/recharge")).andExpect(content().string("reached"));
    }

    @Test
    void closedOrderTypesAreBlockedOnCartEndpointsAndOrdinaryCheckoutPasses() throws Exception {
        disabled(buyer.perform(post("/buyer/trade/carts").param("skuId", "sku-1").param("num", "1").param("cartType", "PINTUAN")));
        disabled(buyer.perform(post("/buyer/trade/carts").param("skuId", "sku-1").param("num", "1").param("cartType", "POINTS")));
        disabled(buyer.perform(post("/buyer/trade/carts").param("skuId", "sku-seckill").param("num", "1").param("cartType", "BUY_NOW")));
        disabled(buyer.perform(get("/buyer/trade/carts/checked").param("way", "KANJIA")));
        disabled(buyer.perform(post("/buyer/trade/carts/create/trade").contentType(MediaType.APPLICATION_JSON)
                .content("{\"client\":\"PC\", \"way\" : \"PINTUAN\", \"remark\":[]}")));

        buyer.perform(post("/buyer/trade/carts").param("skuId", "sku-1").param("num", "1").param("cartType", "BUY_NOW"))
                .andExpect(content().string("reached"));
        buyer.perform(post("/buyer/trade/carts").param("skuId", "sku-1").param("num", "1")).andExpect(content().string("reached"));
        buyer.perform(get("/buyer/trade/carts/checked").param("way", "CART")).andExpect(content().string("reached CART"));
        String body = "{\"client\":\"PC\",\"way\":\"BUY_NOW\",\"remark\":[]}";
        buyer.perform(post("/buyer/trade/carts/create/trade").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(content().string("reached " + body));
    }

    private static void disabled(org.springframework.test.web.servlet.ResultActions r) throws Exception {
        r.andExpect(status().isOk()).andExpect(jsonPath("$.success").value(false)).andExpect(jsonPath("$.code").value(91001));
    }
}
