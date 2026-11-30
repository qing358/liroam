package com.liroam.shell.mp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

import javax.sql.DataSource;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.support.TransactionTemplate;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.liroam.common.audit.AuditLog;
import com.liroam.common.setting.SettingScope;
import com.liroam.common.setting.Settings;
import com.liroam.common.web.LiroamApiExceptionHandler;
import com.liroam.common.web.UserFacingException;
import com.liroam.schema.testing.ItSchema;
import com.liroam.shell.mp.WechatMpGateway.CodeSession;

import cn.lili.cache.Cache;
import cn.lili.common.enums.ResultCode;
import cn.lili.common.exception.ServiceException;
import cn.lili.common.security.token.Token;
import cn.lili.modules.connect.entity.dto.ConnectAuthUser;
import cn.lili.modules.distribution.service.DistributionCustomerRelationService;
import cn.lili.modules.member.entity.dos.Member;
import cn.lili.modules.member.service.MemberService;
import cn.lili.modules.member.token.MemberTokenGenerate;
import cn.lili.modules.sms.SmsUtil;
import cn.lili.modules.verification.entity.enums.VerificationEnums;

/**
 * MP-1 端到端控制器与 MySQL 事务集成测试：
 * 覆盖老会员静默直登、未绑用户票据与 PC 老会员归并并同事务写实 li_connect、新手机号注册与分销绑定、
 * 短信兜底归并绑 openid、切换手机号幂等重绑 openid、过期/已消费票据拒绝、事务回滚原子性及 public-config 匿名读取。
 */
class MpBuyerControllerTest {

    private static DataSource ds;
    private static JdbcClient jdbc;
    private static DataSourceTransactionManager txManager;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final AtomicLong idSeq = new AtomicLong(900001L);

    private WechatMpGateway gateway;
    private MemberService memberService;
    private MemberTokenGenerate tokenGenerate;
    private SmsUtil smsUtil;
    private DistributionCustomerRelationService distributionRelationService;
    @SuppressWarnings("unchecked")
    private Cache<Object> cache = mock(Cache.class);
    private Map<String, Object> redisStore;
    private MockEnvironment env;
    private Settings settings;
    private MockMvc mvc;

    @BeforeAll
    static void initDb() {
        ds = ItSchema.migrated("mp_buyer_auth");
        jdbc = JdbcClient.create(ds);
        txManager = new DataSourceTransactionManager(ds);
        jdbc.sql("""
                CREATE TABLE li_member (
                  id varchar(64) NOT NULL PRIMARY KEY,
                  username varchar(255),
                  password varchar(255),
                  nick_name varchar(255),
                  mobile varchar(64),
                  disabled bit(1),
                  delete_flag bit(1),
                  have_store bit(1),
                  client_enum varchar(64),
                  last_login_date datetime(6)
                ) CHARACTER SET utf8mb4
                """).update();
        jdbc.sql("""
                CREATE TABLE li_connect (
                  id bigint NOT NULL PRIMARY KEY,
                  create_by varchar(255),
                  create_time datetime(6),
                  union_id varchar(255),
                  union_type varchar(255),
                  user_id varchar(255)
                ) CHARACTER SET utf8mb4
                """).update();
        jdbc.sql("""
                CREATE TABLE li_article (
                  id bigint NOT NULL PRIMARY KEY,
                  title varchar(255),
                  type varchar(64),
                  open_status bit(1),
                  delete_flag bit(1)
                ) CHARACTER SET utf8mb4
                """).update();
    }

    @BeforeEach
    void setUp() {
        jdbc.sql("DELETE FROM li_connect").update();
        jdbc.sql("DELETE FROM li_member").update();
        jdbc.sql("DELETE FROM li_article").update();
        jdbc.sql("DELETE FROM lr_setting WHERE setting_key IN ('support.hours', 'support.phone')").update();

        redisStore = new ConcurrentHashMap<>();
        reset(cache);
        when(cache.getString(anyString())).thenAnswer(inv -> {
            Object v = redisStore.get(inv.getArgument(0));
            return v == null ? null : v.toString();
        });
        when(cache.get(anyString())).thenAnswer(inv -> redisStore.get(inv.getArgument(0)));
        doAnswer(inv -> {
            redisStore.put(inv.getArgument(0), inv.getArgument(1));
            return null;
        }).when(cache).put(anyString(), any(), anyLong());
        doAnswer(inv -> {
            redisStore.remove(inv.getArgument(0));
            return null;
        }).when(cache).remove(anyString());

        gateway = mock(WechatMpGateway.class);
        memberService = sqlBackedMemberService();
        tokenGenerate = mock(MemberTokenGenerate.class);
        when(tokenGenerate.createToken(any(Member.class), anyBoolean())).thenAnswer(inv -> {
            Member m = inv.getArgument(0);
            Token t = new Token();
            t.setAccessToken("at_" + m.getId());
            t.setRefreshToken("rt_" + m.getId());
            return t;
        });
        smsUtil = mock(SmsUtil.class);
        distributionRelationService = mock(DistributionCustomerRelationService.class);

        env = new MockEnvironment();
        settings = new Settings(jdbc, new AuditLog(jdbc));
        MpAuthService authService = new MpAuthService(gateway, memberService, tokenGenerate, smsUtil,
                distributionRelationService, cache, jdbc, new TransactionTemplate(txManager), objectMapper,
                Duration.ofMinutes(5));
        MpPublicConfigService publicConfigService = new MpPublicConfigService(settings, env, jdbc);
        MpBuyerController controller = new MpBuyerController(authService, publicConfigService);
        mvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new LiroamApiExceptionHandler())
                .build();
    }

    private MemberService sqlBackedMemberService() {
        MemberService svc = mock(MemberService.class);
        when(svc.findByMobile(anyString())).thenAnswer(inv -> queryMemberBy("mobile", inv.getArgument(0)));
        when(svc.findByUsername(anyString())).thenAnswer(inv -> queryMemberBy("username", inv.getArgument(0)));
        when(svc.getById(any(java.io.Serializable.class))).thenAnswer(inv -> queryMemberBy("id", inv.getArgument(0).toString()));
        when(svc.autoRegister(any(ConnectAuthUser.class))).thenAnswer(inv -> {
            ConnectAuthUser u = inv.getArgument(0);
            String id = String.valueOf(idSeq.incrementAndGet());
            jdbc.sql("""
                    INSERT INTO li_member (id, username, password, nick_name, mobile, disabled, delete_flag, have_store, client_enum, last_login_date)
                    VALUES (?, ?, 'pwd', ?, ?, b'1', b'0', b'0', 'WECHAT_MP', UTC_TIMESTAMP(6))
                    """).params(id, u.getUsername(), "用户" + id, u.getPhone()).update();
            return queryMemberBy("id", id);
        });
        return svc;
    }

    private static Member queryMemberBy(String col, String val) {
        return jdbc.sql("""
                SELECT id, username, nick_name, mobile, disabled, delete_flag, client_enum
                FROM li_member WHERE %s = ? AND (delete_flag IS NULL OR delete_flag = b'0')
                """.formatted(col))
                .param(val)
                .query((rs, rowNum) -> {
                    Member m = new Member();
                    m.setId(rs.getString("id"));
                    m.setUsername(rs.getString("username"));
                    m.setNickName(rs.getString("nick_name"));
                    m.setMobile(rs.getString("mobile"));
                    m.setDisabled(rs.getObject("disabled") == null ? Boolean.TRUE : rs.getBoolean("disabled"));
                    m.setDeleteFlag(rs.getObject("delete_flag") != null && rs.getBoolean("delete_flag"));
                    m.setClientEnum(rs.getString("client_enum"));
                    return m;
                }).optional().orElse(null);
    }

    private static void insertPcMember(String id, String mobile, boolean enabled) {
        jdbc.sql("""
                INSERT INTO li_member (id, username, password, nick_name, mobile, disabled, delete_flag, have_store, client_enum)
                VALUES (?, ?, 'pwd', 'PC老会员', ?, ?, b'0', b'0', 'PC')
                """).params(id, "m" + mobile, mobile, enabled).update();
    }

    private static void insertConnect(long id, String userId, String unionType, String unionId) {
        jdbc.sql("INSERT INTO li_connect (id, create_by, create_time, user_id, union_type, union_id) VALUES (?, 'test', UTC_TIMESTAMP(6), ?, ?, ?)")
                .params(id, userId, unionType, unionId).update();
    }

    private static Map<String, String> connectsOf(String userId) {
        return jdbc.sql("SELECT union_type, union_id FROM li_connect WHERE user_id = ?")
                .param(userId)
                .query(rs -> {
                    Map<String, String> out = new ConcurrentHashMap<>();
                    while (rs.next()) {
                        out.put(rs.getString("union_type"), rs.getString("union_id"));
                    }
                    return out;
                });
    }

    @Test
    void case1_boundMemberSilentDirectLoginIssuesBuyerTokenImmediately() throws Exception {
        insertPcMember("M-OLD-1", "13812345678", true);
        insertConnect(101L, "M-OLD-1", "WECHAT_MP_OPEN_ID", "oid_bound_1");
        when(gateway.code2Session("wx_login_1")).thenReturn(new CodeSession("oid_bound_1", "uid_bound_1"));

        mvc.perform(post("/buyer/liroam/mp/auth/session")
                        .header("uuid", "u-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"loginCode\":\"wx_login_1\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.result.authenticated").value(true))
                .andExpect(jsonPath("$.result.needBindPhone").value(false))
                .andExpect(jsonPath("$.result.accessToken").value("at_M-OLD-1"))
                .andExpect(jsonPath("$.result.refreshToken").value("rt_M-OLD-1"))
                .andExpect(jsonPath("$.result.memberId").value("M-OLD-1"))
                .andExpect(jsonPath("$.result.mobileMasked").value("138****5678"))
                .andExpect(jsonPath("$.result.sessionTicket").doesNotExist());

        // 顺带补齐开放平台 unionid 记录
        assertThat(connectsOf("M-OLD-1"))
                .containsEntry("WECHAT_MP_OPEN_ID", "oid_bound_1")
                .containsEntry("WECHAT_UNION_ID", "uid_bound_1");
    }

    @Test
    void case1b_memberBoundOnlyByUnionIdAutoBackfillsMpOpenIdAndDirectLogsIn() throws Exception {
        insertPcMember("M-UNION-1", "13700009999", true);
        insertConnect(102L, "M-UNION-1", "WECHAT_UNION_ID", "uid_shared_9");
        when(gateway.code2Session("wx_login_u")).thenReturn(new CodeSession("oid_mp_new_9", "uid_shared_9"));

        mvc.perform(post("/buyer/liroam/mp/auth/session")
                        .header("uuid", "u-2")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"loginCode\":\"wx_login_u\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.authenticated").value(true))
                .andExpect(jsonPath("$.result.memberId").value("M-UNION-1"));

        assertThat(connectsOf("M-UNION-1"))
                .containsEntry("WECHAT_MP_OPEN_ID", "oid_mp_new_9")
                .containsEntry("WECHAT_UNION_ID", "uid_shared_9");
    }

    @Test
    void case2_unboundUserGetsSessionTicketAndPhoneLoginMergesExistingPcMemberAndWritesConnectAtomically() throws Exception {
        // PC 老会员在库中已有手机号，但没有任何 li_connect 记录
        insertPcMember("M-PC-88", "13688886666", true);
        when(gateway.code2Session("wx_login_unbound")).thenReturn(new CodeSession("oid_pc_merge", "uid_pc_merge"));
        when(gateway.resolvePhoneNumber("phone_code_88")).thenReturn("13688886666");

        MvcResult sessionRes = mvc.perform(post("/buyer/liroam/mp/auth/session")
                        .header("uuid", "u-pc")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"loginCode\":\"wx_login_unbound\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.result.authenticated").value(false))
                .andExpect(jsonPath("$.result.needBindPhone").value(true))
                .andExpect(jsonPath("$.result.sessionTicket").isNotEmpty())
                .andExpect(jsonPath("$.result.bindTicket").isNotEmpty())
                .andExpect(jsonPath("$.result.accessToken").doesNotExist())
                .andReturn();

        String bodyStr = sessionRes.getResponse().getContentAsString();
        // 绝不向前端暴露裸 openid 或 unionid
        assertThat(bodyStr).doesNotContain("oid_pc_merge").doesNotContain("uid_pc_merge");

        JsonNode root = objectMapper.readTree(bodyStr);
        String sessionTicket = root.path("result").path("sessionTicket").asText();
        assertThat(root.path("result").path("bindTicket").asText()).isEqualTo(sessionTicket);

        // 用微信手机号快速验证 code 登录，命中 PC 老会员 M-PC-88
        mvc.perform(post("/buyer/liroam/mp/auth/phone-login")
                        .header("uuid", "u-pc")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"sessionTicket":"%s","phoneCode":"phone_code_88","distributionId":"DIST-IGNORED-FOR-OLD"}
                                """.formatted(sessionTicket)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.result.authenticated").value(true))
                .andExpect(jsonPath("$.result.memberId").value("M-PC-88"))
                .andExpect(jsonPath("$.result.newMember").value(false))
                .andExpect(jsonPath("$.result.accessToken").value("at_M-PC-88"))
                .andExpect(jsonPath("$.result.mobileMasked").value("136****6666"));

        // 老会员不触发新客分销锁客覆盖，且 li_connect 已写实 WECHAT_MP_OPEN_ID 与 WECHAT_UNION_ID
        verify(distributionRelationService, never()).bindOnScan(anyString(), anyString(), anyString());
        assertThat(connectsOf("M-PC-88"))
                .containsEntry("WECHAT_MP_OPEN_ID", "oid_pc_merge")
                .containsEntry("WECHAT_UNION_ID", "uid_pc_merge");
        assertThat(jdbc.sql("SELECT COUNT(*) FROM li_member WHERE mobile = '13688886666'").query(Long.class).single()).isEqualTo(1L);

        // 下次再打开小程序走 session 即可静默直登同一会员
        mvc.perform(post("/buyer/liroam/mp/auth/session")
                        .header("uuid", "u-pc")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"loginCode\":\"wx_login_unbound\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.authenticated").value(true))
                .andExpect(jsonPath("$.result.memberId").value("M-PC-88"));
    }

    @Test
    void case3_newPhoneAutoRegistersMemberBindsDistributionAndWritesConnect() throws Exception {
        when(gateway.code2Session("wx_new_1")).thenReturn(new CodeSession("oid_new_1", null));
        when(gateway.resolvePhoneNumber("pcode_new_1")).thenReturn("13911112222");

        String ticket = obtainTicket("wx_new_1");

        MvcResult loginRes = mvc.perform(post("/buyer/liroam/mp/auth/phone-login")
                        .header("uuid", "u-new")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"bindTicket":"%s","phoneCode":"pcode_new_1","distributionId":"DIST-100"}
                                """.formatted(ticket)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.result.newMember").value(true))
                .andExpect(jsonPath("$.result.mobileMasked").value("139****2222"))
                .andReturn();

        String newMemberId = objectMapper.readTree(loginRes.getResponse().getContentAsString())
                .path("result").path("memberId").asText();
        assertThat(newMemberId).isNotBlank();
        verify(distributionRelationService).bindOnScan(eq("DIST-100"), eq(newMemberId), anyString());
        assertThat(connectsOf(newMemberId)).containsOnly(Map.entry("WECHAT_MP_OPEN_ID", "oid_new_1"));
    }

    @Test
    void case3b_invalidDistributionIdDoesNotBreakNewMemberRegistration() throws Exception {
        when(gateway.code2Session("wx_new_bad_dist")).thenReturn(new CodeSession("oid_bad_dist", null));
        when(gateway.resolvePhoneNumber("pcode_bad_dist")).thenReturn("13933334444");
        doThrow(new ServiceException(ResultCode.DISTRIBUTION_NOT_EXIST))
                .when(distributionRelationService).bindOnScan(eq("DIST-GONE"), anyString(), anyString());

        String ticket = obtainTicket("wx_new_bad_dist");

        mvc.perform(post("/buyer/liroam/mp/auth/phone-login")
                        .header("uuid", "u-dist")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"sessionTicket":"%s","phoneCode":"pcode_bad_dist","distributionId":"DIST-GONE"}
                                """.formatted(ticket)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.result.newMember").value(true));
    }

    @Test
    void case3c_connectWriteFailureRollsBackNewMemberAndPreservesTicket() throws Exception {
        when(gateway.code2Session("wx_tx_fail")).thenReturn(new CodeSession("oid_tx_fail", null));
        when(gateway.resolvePhoneNumber("pcode_tx_fail")).thenReturn("13955556666");
        String ticket = obtainTicket("wx_tx_fail");

        // 用超长 union_id (>255) 模拟 li_connect 写入失败，验证同事务新建的 li_member 被原子回滚且票据未误删
        String overlongOpenId = "x".repeat(300);
        redisStore.put(MpAuthService.ticketCacheKey(ticket), "{\"openId\":\"" + overlongOpenId + "\",\"unionId\":null}");
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> mvc.perform(post("/buyer/liroam/mp/auth/phone-login")
                .header("uuid", "u-tx")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"sessionTicket\":\"" + ticket + "\",\"phoneCode\":\"pcode_tx_fail\"}")))
                .isNotNull();

        assertThat(jdbc.sql("SELECT COUNT(*) FROM li_member WHERE mobile = '13955556666'").query(Long.class).single())
                .as("li_connect 失败时同事务新建会员必须完整回滚，绝不留下无 openid 的半拉子会员")
                .isZero();
        assertThat(redisStore).containsKey(MpAuthService.ticketCacheKey(ticket));
    }

    @Test
    void case4_smsLoginFallbackVerifiesCodeMergesMemberAndBindsOpenId() throws Exception {
        insertPcMember("M-SMS-1", "13500001111", true);
        when(gateway.code2Session("wx_sms_1")).thenReturn(new CodeSession("oid_sms_1", "uid_sms_1"));
        when(smsUtil.verifyCode("13500001111", VerificationEnums.LOGIN, "uuid-sms-1", "000000")).thenReturn(false);
        when(smsUtil.verifyCode("13500001111", VerificationEnums.LOGIN, "uuid-sms-1", "111111")).thenReturn(true);

        String ticket = obtainTicket("wx_sms_1");

        // 输错短信验证码时返回 400 错误，但不销毁有效期内票据，允许用户重输验证码
        mvc.perform(post("/buyer/liroam/mp/auth/sms-login")
                        .header("uuid", "uuid-sms-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"sessionTicket":"%s","mobile":"13500001111","code":"000000"}
                                """.formatted(ticket)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.code").value(400));

        // 输入正确验证码（含测试模式 111111）归并成功并写实 li_connect
        mvc.perform(post("/buyer/liroam/mp/auth/sms-login")
                        .header("uuid", "uuid-sms-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"sessionTicket":"%s","mobile":"13500001111","code":"111111"}
                                """.formatted(ticket)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.result.memberId").value("M-SMS-1"))
                .andExpect(jsonPath("$.result.accessToken").value("at_M-SMS-1"));

        assertThat(connectsOf("M-SMS-1"))
                .containsEntry("WECHAT_MP_OPEN_ID", "oid_sms_1")
                .containsEntry("WECHAT_UNION_ID", "uid_sms_1");
    }

    @Test
    void case5_switchingPhoneNumberRebindsOpenIdCleanlyAndIdempotently() throws Exception {
        insertPcMember("M-A", "13800000001", true);
        insertPcMember("M-B", "13800000002", true);
        insertConnect(201L, "M-A", "WECHAT_MP_OPEN_ID", "oid_switch");
        insertConnect(202L, "M-A", "WECHAT_UNION_ID", "uid_switch");

        // 用户退出登录后，用同一微信号切换登录 M-B（如通过短信验证码切换账号）
        redisStore.put(MpAuthService.ticketCacheKey("t_rebind_1"), "{\"openId\":\"oid_switch\",\"unionId\":\"uid_switch\"}");
        when(smsUtil.verifyCode("13800000002", VerificationEnums.LOGIN, "u-sw", "111111")).thenReturn(true);

        mvc.perform(post("/buyer/liroam/mp/auth/sms-login")
                        .header("uuid", "u-sw")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"sessionTicket":"t_rebind_1","mobile":"13800000002","code":"111111"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.result.memberId").value("M-B"));

        assertThat(connectsOf("M-A")).isEmpty();
        assertThat(connectsOf("M-B"))
                .containsEntry("WECHAT_MP_OPEN_ID", "oid_switch")
                .containsEntry("WECHAT_UNION_ID", "uid_switch");

        // 再次用同一 openid 登录同一手机号 M-B，保持幂等不报错、不产生重复行
        redisStore.put(MpAuthService.ticketCacheKey("t_rebind_2"), "{\"openId\":\"oid_switch\",\"unionId\":\"uid_switch\"}");
        when(smsUtil.verifyCode("13800000002", VerificationEnums.LOGIN, "u-sw", "111111")).thenReturn(true);
        mvc.perform(post("/buyer/liroam/mp/auth/sms-login")
                        .header("uuid", "u-sw")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"sessionTicket":"t_rebind_2","mobile":"13800000002","code":"111111"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.result.memberId").value("M-B"));

        Long totalRows = jdbc.sql("SELECT COUNT(*) FROM li_connect WHERE union_id = 'oid_switch'").query(Long.class).single();
        assertThat(totalRows).isEqualTo(1L);
    }

    @Test
    void case6_expiredInvalidOrConsumedSessionTicketIsRejected() throws Exception {
        when(gateway.code2Session("wx_once")).thenReturn(new CodeSession("oid_once", null));
        when(gateway.resolvePhoneNumber("pcode_once")).thenReturn("13400001234");

        // 伪造/过期不存在的 ticket 直接拒绝，不调微信手机号接口
        mvc.perform(post("/buyer/liroam/mp/auth/phone-login")
                        .header("uuid", "u-exp")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sessionTicket\":\"expired_or_fake_ticket\",\"phoneCode\":\"pcode_once\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.message").value("登录会话已过期，请重新登录"));
        verify(gateway, never()).resolvePhoneNumber(anyString());

        // 正常消费一次后，再次重放同一 ticket 必须拒绝
        String ticket = obtainTicket("wx_once");
        mvc.perform(post("/buyer/liroam/mp/auth/phone-login")
                        .header("uuid", "u-exp")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"sessionTicket":"%s","phoneCode":"pcode_once"}
                                """.formatted(ticket)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));

        mvc.perform(post("/buyer/liroam/mp/auth/phone-login")
                        .header("uuid", "u-exp")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"sessionTicket":"%s","phoneCode":"pcode_once"}
                                """.formatted(ticket)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.code").value(400));
    }

    @Test
    void case6b_disabledMemberIsRejectedAcrossSessionAndPhoneLogin() throws Exception {
        insertPcMember("M-BANNED", "13300004444", false);
        insertConnect(301L, "M-BANNED", "WECHAT_MP_OPEN_ID", "oid_banned");
        when(gateway.code2Session("wx_banned")).thenReturn(new CodeSession("oid_banned", null));

        mvc.perform(post("/buyer/liroam/mp/auth/session")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"loginCode\":\"wx_banned\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message").value("账号已被禁用"));

        redisStore.put(MpAuthService.ticketCacheKey("t_ban"), "{\"openId\":\"oid_other\",\"unionId\":null}");
        when(gateway.resolvePhoneNumber("pcode_ban")).thenReturn("13300004444");
        mvc.perform(post("/buyer/liroam/mp/auth/phone-login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sessionTicket\":\"t_ban\",\"phoneCode\":\"pcode_ban\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message").value("账号已被禁用"));
    }

    @Test
    void case7_publicConfigReturnsEmptyStringsByDefaultAndReadsSettingsOrEnvAndArticleRefs() throws Exception {
        // 默认未配置时返回空串，绝不编造硬编码客服电话或时间；返回品牌名与半屏收银小程序 AppID
        mvc.perform(get("/buyer/liroam/mp/public-config"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("max-age=300")))
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.result.brandName").value("轻游"))
                .andExpect(jsonPath("$.result.embeddedMpAppId").value("wx889424d565967811"))
                .andExpect(jsonPath("$.result.supportHours").value(""))
                .andExpect(jsonPath("$.result.supportPhone").value(""))
                .andExpect(jsonPath("$.result.userAgreementArticleType").value("USER_AGREEMENT"))
                .andExpect(jsonPath("$.result.privacyPolicyArticleType").value("PRIVACY_POLICY"))
                .andExpect(jsonPath("$.result.userAgreementArticleId").value(""))
                .andExpect(jsonPath("$.result.privacyPolicyArticleId").value(""));

        // 写入协议文章与环境变量回落值
        jdbc.sql("""
                INSERT INTO li_article (id, title, type, open_status, delete_flag) VALUES
                  (1371992704333905920, '用户协议', 'USER_AGREEMENT', b'1', b'0'),
                  (1371779927900160000, '隐私策略', 'PRIVACY_POLICY', b'1', b'0')
                """).update();
        env.setProperty("NUXT_PUBLIC_SUPPORT_HOURS", "每天 09:00-21:00");
        env.setProperty("NUXT_PUBLIC_SUPPORT_PHONE", "400-000-0000");

        mvc.perform(get("/buyer/liroam/mp/public-config"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.supportHours").value("每天 09:00-21:00"))
                .andExpect(jsonPath("$.result.supportPhone").value("400-000-0000"))
                .andExpect(jsonPath("$.result.userAgreementArticleId").value("1371992704333905920"))
                .andExpect(jsonPath("$.result.privacyPolicyArticleId").value("1371779927900160000"));

        // lr_setting 运营配置优先级高于环境变量
        settings.set(MpPublicConfigService.SUPPORT_HOURS, SettingScope.GLOBAL, "每天 08:30-22:30", "admin");
        settings.set(MpPublicConfigService.SUPPORT_PHONE, SettingScope.GLOBAL, "0531-88888888", "admin");

        mvc.perform(get("/buyer/liroam/mp/public-config"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.supportHours").value("每天 08:30-22:30"))
                .andExpect(jsonPath("$.result.supportPhone").value("0531-88888888"));
    }

    private String obtainTicket(String loginCode) throws Exception {
        MvcResult res = mvc.perform(post("/buyer/liroam/mp/auth/session")
                        .header("uuid", "u-init")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"loginCode\":\"" + loginCode + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.authenticated").value(false))
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString())
                .path("result").path("sessionTicket").asText();
    }
}
