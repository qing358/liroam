package com.liroam.pricing.destination;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import com.liroam.common.setting.SettingScope;
import com.liroam.common.web.CurrentActor;
import com.liroam.common.web.LiroamApiExceptionHandler;
import com.liroam.common.web.UserFacingException;
import com.liroam.pricing.PricingSettings;
import com.liroam.pricing.region.RegionDictionary;
import com.liroam.pricing.testing.PricedCatalog;
import com.liroam.pricing.testing.PricingFixture;
import com.liroam.pricing.web.DestinationBuyerController;
import com.liroam.pricing.web.DestinationManagerController;

import tools.jackson.databind.json.JsonMapper;

/**
 * 后台「旅行卡配置 › 目的地」：区域组（成员、类型、英文名、别名、大洲）与热门目的地排序；写操作留审计，改完买家目的地接口即反映。
 * 目录：日本 / 中国 / 香港各 1 个在售，泰国只有使用区域无在售；区域组「亚洲两地」（日本 + 中国）1 个在售。
 */
class DestinationAdminApiTest {

    private static final CurrentActor OPERATOR = new CurrentActor() {
        @Override
        public String requireMemberId() {
            throw new UserFacingException("请先登录买家账号");
        }

        @Override
        public String requireOperator() {
            return "manager:tester";
        }
    };

    private static final JsonMapper JSON = new JsonMapper();

    private PricingFixture f;
    private MockMvc manager;
    private MockMvc buyer;
    private long asia;

    @BeforeEach
    void setUp() {
        f = PricingFixture.create("pricing_destination_admin");
        PricedCatalog c = PricedCatalog.seed(f);
        f.jdbc.update("INSERT INTO lr_usage_region (code, name_zh, continent) VALUES ('TH', '泰国', '亚洲')");
        DestinationsApiTest.FakeShelf shelf = new DestinationsApiTest.FakeShelf();
        for (String code : new String[] {"JP", "CN", "HK"}) {
            f.sku(code + "-1", c.supplier, c.product, code, "ESIM", c.plan2gb);
            shelf.put(code + "-1", 2990);
        }
        asia = f.regionGroup("ASIA2", "JP", "CN");
        f.jdbc.update("UPDATE lr_region_group SET name_zh = '亚洲两地' WHERE id = ?", asia);
        f.groupSku("ASIA-1", c.supplier, c.product, asia, "ESIM", c.plan2gb);
        shelf.put("ASIA-1", 6990);
        f.settings.set(PricingSettings.DESTINATION_HOT_CODES, SettingScope.GLOBAL, "JP", "manager:ops");

        Destinations destinations = new Destinations(f.client, f.settings, RegionDictionary.load(), f.describer, shelf);
        DestinationAdmin admin = new DestinationAdmin(f.client, f.tx, f.settings, f.audit, RegionDictionary.load(), destinations);
        manager = MockMvcBuilders.standaloneSetup(new DestinationManagerController(OPERATOR, admin))
                .setControllerAdvice(new LiroamApiExceptionHandler()).build();
        buyer = MockMvcBuilders.standaloneSetup(new DestinationBuyerController(destinations))
                .setControllerAdvice(new LiroamApiExceptionHandler()).build();
    }

    @Test
    void listsUsageRegionsForPickerAndGroupsWithMembersAndListedCount() throws Exception {
        manager.perform(get("/manager/liroam/destinations/regions"))
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.result[*].code", contains("CN", "HK", "JP", "TH")))
                .andExpect(jsonPath("$.result[2].nameZh").value("日本"))
                .andExpect(jsonPath("$.result[2].nameEn").value("Japan"))
                .andExpect(jsonPath("$.result[2].continent").value("亚洲"));

        manager.perform(get("/manager/liroam/destinations/groups"))
                .andExpect(jsonPath("$.result[*].code", contains("ASIA2")))
                .andExpect(jsonPath("$.result[0].id").value(asia))
                .andExpect(jsonPath("$.result[0].nameZh").value("亚洲两地"))
                .andExpect(jsonPath("$.result[0].kind").value("REGION_GROUP"))
                .andExpect(jsonPath("$.result[0].aliases").isEmpty())
                .andExpect(jsonPath("$.result[0].regionCodes", contains("CN", "JP")))
                .andExpect(jsonPath("$.result[0].listedSkuCount").value(1));
    }

    @Test
    void createRejectsInvalidInputThenCreatesWithAudit() throws Exception {
        rejected(post("/manager/liroam/destinations/groups"), null, "请填写区域组信息");
        rejected(post("/manager/liroam/destinations/groups"), group("asia", "亚洲", "REGION_GROUP", "JP", "CN"), "区域组代码须为");
        rejected(post("/manager/liroam/destinations/groups"), group("ASIA2", "亚洲", "REGION_GROUP", "JP", "CN"), "区域组代码 ASIA2 已存在");
        rejected(post("/manager/liroam/destinations/groups"), group("JP", "日本组", "REGION_GROUP", "JP", "CN"), "JP 已是国家 / 地区代码");
        rejected(post("/manager/liroam/destinations/groups"), group("SEA", " ", "REGION_GROUP", "JP", "CN"), "请填写中文名");
        rejected(post("/manager/liroam/destinations/groups"), group("SEA", "东南亚", "COUNTRY", "JP", "CN"), "类型只能是");
        rejected(post("/manager/liroam/destinations/groups"), group("SEA", "东南亚", "REGION_GROUP", "TH", "TH"), "至少选两个国家 / 地区");
        rejected(post("/manager/liroam/destinations/groups"), group("SEA", "东南亚", "REGION_GROUP", "TH", "ZZ"), "没有国家 / 地区 ZZ");
        Map<String, Object> longAliases = group("SEA", "东南亚", "REGION_GROUP", "TH", "HK");
        longAliases.put("aliases", List.of("别".repeat(513)));
        rejected(post("/manager/liroam/destinations/groups"), longAliases, "别名合计最长 512 字");
        assertThat(f.count("SELECT COUNT(*) FROM lr_region_group WHERE code IN ('SEA', 'asia', 'JP')")).isZero();

        Map<String, Object> sea = group("SEA", "东南亚", "GLOBAL", "TH", "HK");
        sea.put("nameEn", "Southeast Asia");
        sea.put("aliases", List.of(" dongnanya ", "东南亚多国", "", "dongnanya"));
        sea.put("continent", "亚洲");
        send(post("/manager/liroam/destinations/groups"), sea)
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.result.code").value("SEA"))
                .andExpect(jsonPath("$.result.kind").value("GLOBAL"))
                .andExpect(jsonPath("$.result.nameEn").value("Southeast Asia"))
                .andExpect(jsonPath("$.result.aliases", contains("dongnanya", "东南亚多国")))
                .andExpect(jsonPath("$.result.continent").value("亚洲"))
                .andExpect(jsonPath("$.result.regionCodes", contains("HK", "TH")))
                .andExpect(jsonPath("$.result.listedSkuCount").value(0));
        assertThat(f.jdbc.queryForObject("SELECT aliases FROM lr_region_group WHERE code = 'SEA'", String.class)).isEqualTo("dongnanya,东南亚多国");
        Map<String, Object> audit = f.jdbc.queryForMap("SELECT actor, target_type, before_json, CAST(after_json AS CHAR) AS after_json FROM lr_audit_log "
                + "WHERE action = 'REGION_GROUP_CREATE'");
        assertThat(audit.get("actor")).isEqualTo("manager:tester");
        assertThat(audit.get("target_type")).isEqualTo("REGION_GROUP");
        assertThat(audit.get("before_json")).isNull();
        assertThat((String) audit.get("after_json")).contains("\"SEA\"", "Southeast Asia", "\"TH\"", "\"HK\"", "GLOBAL");
    }

    @Test
    void editingGroupShowsOnBuyerDestinationsAndIsAudited() throws Exception {
        buyer.perform(get("/buyer/liroam/destinations").param("q", "xianggang"))
                .andExpect(jsonPath("$.result[*].code", not(hasItem("ASIA2"))));

        Map<String, Object> edit = group("IGNORED", "亚洲三地", "GLOBAL", "JP", "CN", "HK");
        edit.put("nameEn", "Asia 3");
        edit.put("aliases", List.of("yazhou"));
        edit.put("continent", "亚洲");
        send(put("/manager/liroam/destinations/groups/{id}", asia), edit)
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.result.code").value("ASIA2"))
                .andExpect(jsonPath("$.result.regionCodes", contains("CN", "HK", "JP")));

        buyer.perform(get("/buyer/liroam/destinations").param("q", "xianggang"))
                .andExpect(jsonPath("$.result[*].code", contains("HK", "ASIA2")))
                .andExpect(jsonPath("$.result[1].nameZh").value("亚洲三地"))
                .andExpect(jsonPath("$.result[1].nameEn").value("Asia 3"))
                .andExpect(jsonPath("$.result[1].kind").value("GLOBAL"))
                .andExpect(jsonPath("$.result[1].continent").value("亚洲"))
                .andExpect(jsonPath("$.result[1].aliases", contains("yazhou")))
                .andExpect(jsonPath("$.result[1].regionCount").value(3));

        Map<String, Object> audit = f.jdbc.queryForMap("SELECT target_id, CAST(before_json AS CHAR) AS b, CAST(after_json AS CHAR) AS a FROM lr_audit_log "
                + "WHERE action = 'REGION_GROUP_UPDATE'");
        assertThat(audit.get("target_id")).isEqualTo(Long.toString(asia));
        assertThat((String) audit.get("b")).contains("亚洲两地").doesNotContain("\"HK\"");
        assertThat((String) audit.get("a")).contains("亚洲三地", "\"HK\"");

        rejected(put("/manager/liroam/destinations/groups/{id}", 999_999), group("X", "不存在", "REGION_GROUP", "JP", "CN"), "区域组不存在");
        rejected(put("/manager/liroam/destinations/groups/{id}", asia), group("X", "亚洲", "REGION_GROUP", "JP"), "至少选两个国家 / 地区");
        manager.perform(get("/manager/liroam/destinations/groups")).andExpect(jsonPath("$.result[0].regionCodes", contains("CN", "HK", "JP")));
    }

    @Test
    void hotDestinationsReorderBuyerListAndAreAudited() throws Exception {
        manager.perform(get("/manager/liroam/destinations/hot"))
                .andExpect(jsonPath("$.result[*].code", contains("JP")))
                .andExpect(jsonPath("$.result[0].nameZh").value("日本"))
                .andExpect(jsonPath("$.result[0].kind").value("COUNTRY"))
                .andExpect(jsonPath("$.result[0].onSale").value(true));

        rejected(put("/manager/liroam/destinations/hot"), Map.of("codes", List.of("HK", "ZZ")), "目的地代码 ZZ 不存在");
        rejected(put("/manager/liroam/destinations/hot"), null, "请提交热门目的地列表");

        send(put("/manager/liroam/destinations/hot"), Map.of("codes", List.of(" hk ", "ASIA2", "TH", "HK", "")))
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.result[*].code", contains("HK", "ASIA2", "TH")))
                .andExpect(jsonPath("$.result[1].kind").value("REGION_GROUP"))
                .andExpect(jsonPath("$.result[1].nameZh").value("亚洲两地"))
                .andExpect(jsonPath("$.result[2].onSale").value(false));

        buyer.perform(get("/buyer/liroam/destinations"))
                .andExpect(jsonPath("$.result[*].code", contains("HK", "ASIA2", "CN", "JP")))
                .andExpect(jsonPath("$.result[0].hot").value(true))
                .andExpect(jsonPath("$.result[1].hot").value(true))
                .andExpect(jsonPath("$.result[3].hot").value(false));

        Map<String, Object> audit = f.jdbc.queryForMap("SELECT actor, CAST(before_json AS CHAR) AS b, CAST(after_json AS CHAR) AS a FROM lr_audit_log "
                + "WHERE action = 'SETTING_SET' AND target_id LIKE 'destination.hot_codes@%' ORDER BY id DESC LIMIT 1");
        assertThat(audit.get("actor")).isEqualTo("manager:tester");
        assertThat((String) audit.get("b")).contains("JP");
        assertThat((String) audit.get("a")).contains("HK,ASIA2,TH");

        send(put("/manager/liroam/destinations/hot"), Map.of("codes", List.of()))
                .andExpect(jsonPath("$.result").isEmpty());
        buyer.perform(get("/buyer/liroam/destinations")).andExpect(jsonPath("$.result[0].hot").value(false));
    }

    private static Map<String, Object> group(String code, String nameZh, String kind, String... regionCodes) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("code", code);
        body.put("nameZh", nameZh);
        body.put("kind", kind);
        body.put("regionCodes", List.of(regionCodes));
        return body;
    }

    private void rejected(MockHttpServletRequestBuilder request, Object body, String message) throws Exception {
        send(request, body)
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message", containsString(message)));
    }

    private ResultActions send(MockHttpServletRequestBuilder request, Object body) throws Exception {
        request.contentType(MediaType.APPLICATION_JSON);
        if (body != null) {
            request.content(JSON.writeValueAsString(body));
        }
        return manager.perform(request);
    }
}
