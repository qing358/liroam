package com.liroam.shell.mp;

import java.io.IOException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.liroam.common.web.UserFacingException;
import com.liroam.shell.mp.WechatMpGateway.CodeSession;

import cn.lili.cache.Cache;
import cn.lili.common.security.token.Token;
import cn.lili.common.utils.SnowFlake;
import cn.lili.modules.connect.entity.dto.ConnectAuthUser;
import cn.lili.modules.connect.entity.enums.ConnectEnum;
import cn.lili.modules.distribution.service.DistributionCustomerRelationService;
import cn.lili.modules.member.entity.dos.Member;
import cn.lili.modules.member.service.MemberService;
import cn.lili.modules.member.token.MemberTokenGenerate;
import cn.lili.modules.sms.SmsUtil;
import cn.lili.modules.verification.entity.enums.VerificationEnums;

/**
 * 微信小程序登录归并服务：手机号唯一锚点合并 PC 会员，同事务幂等写实 {@code li_connect}。
 */
public class MpAuthService {

    private static final Logger log = LoggerFactory.getLogger(MpAuthService.class);

    public static final Duration DEFAULT_TICKET_TTL = Duration.ofMinutes(5);
    public static final String UNION_TYPE_MP_OPEN_ID = "WECHAT_MP_OPEN_ID";
    public static final String UNION_TYPE_UNION_ID = "WECHAT_UNION_ID";
    private static final String LEGACY_UNION_TYPE_WECHAT = ConnectEnum.WECHAT.name();
    private static final Pattern CN_MOBILE = Pattern.compile("^1\\d{10}$");

    private final WechatMpGateway gateway;
    private final MemberService memberService;
    private final MemberTokenGenerate tokenGenerate;
    private final SmsUtil smsUtil;
    private final DistributionCustomerRelationService distributionRelationService;
    private final Cache<Object> cache;
    private final JdbcClient jdbc;
    private final TransactionTemplate tx;
    private final ObjectMapper objectMapper;
    private final Duration ticketTtl;

    private record TicketPayload(String openId, String unionId) {
    }

    private record BoundOutcome(Member member, boolean newMember) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record SessionResult(
            boolean authenticated,
            boolean needBindPhone,
            String accessToken,
            String refreshToken,
            String memberId,
            String mobileMasked,
            String nickName,
            String face,
            String sessionTicket,
            String bindTicket) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record LoginResult(
            boolean authenticated,
            boolean needBindPhone,
            String accessToken,
            String refreshToken,
            String memberId,
            String mobileMasked,
            String nickName,
            String face,
            boolean newMember) {
    }

    public MpAuthService(WechatMpGateway gateway, MemberService memberService, MemberTokenGenerate tokenGenerate,
            SmsUtil smsUtil, DistributionCustomerRelationService distributionRelationService, Cache<Object> cache,
            JdbcClient jdbc, TransactionTemplate tx, ObjectMapper objectMapper, Duration ticketTtl) {
        this.gateway = Objects.requireNonNull(gateway, "gateway");
        this.memberService = Objects.requireNonNull(memberService, "memberService");
        this.tokenGenerate = Objects.requireNonNull(tokenGenerate, "tokenGenerate");
        this.smsUtil = Objects.requireNonNull(smsUtil, "smsUtil");
        this.distributionRelationService = distributionRelationService;
        this.cache = Objects.requireNonNull(cache, "cache");
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
        this.tx = Objects.requireNonNull(tx, "tx");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper");
        this.ticketTtl = (ticketTtl == null || ticketTtl.isNegative() || ticketTtl.isZero())
                ? DEFAULT_TICKET_TTL
                : ticketTtl;
    }

    static String ticketCacheKey(String ticket) {
        return "{LIROAM_MP_SESSION_TICKET}_" + ticket;
    }

    public SessionResult establishSession(String loginCode) {
        String code = trimToNull(loginCode);
        if (code == null) {
            throw new UserFacingException("微信登录凭证不能为空");
        }
        CodeSession session = gateway.code2Session(code);
        Member matched = findBoundMemberAndBackfill(session);
        if (matched != null) {
            assertMemberEnabled(matched);
            Token token = tokenGenerate.createToken(matched, false);
            return new SessionResult(
                    true,
                    false,
                    token.getAccessToken(),
                    token.getRefreshToken(),
                    matched.getId(),
                    maskMobile(matched.getMobile()),
                    trimToNull(matched.getNickName()),
                    trimToNull(matched.getFace()),
                    null,
                    null);
        }

        String ticket = UUID.randomUUID().toString().replace("-", "");
        String serialized = writeTicketPayload(new TicketPayload(session.openId(), session.unionId()));
        cache.put(ticketCacheKey(ticket), serialized, Math.max(1L, ticketTtl.toSeconds()));
        return new SessionResult(false, true, null, null, null, null, null, null, ticket, ticket);
    }

    public LoginResult phoneLogin(String rawTicket, String rawPhoneCode, String rawDistributionId) {
        String ticket = requireValidTicketString(rawTicket);
        TicketPayload payload = loadTicketPayload(ticket);
        String phoneCode = trimToNull(rawPhoneCode);
        if (phoneCode == null) {
            throw new UserFacingException("手机号授权凭证不能为空");
        }
        String mobile = gateway.resolvePhoneNumber(phoneCode);
        return bindMemberAndIssueToken(ticket, payload, mobile, rawDistributionId);
    }

    public LoginResult smsLogin(String rawTicket, String rawMobile, String rawCode, String rawUuid,
            String rawDistributionId) {
        String ticket = requireValidTicketString(rawTicket);
        TicketPayload payload = loadTicketPayload(ticket);
        String mobile = trimToNull(rawMobile);
        if (mobile == null || !CN_MOBILE.matcher(mobile).matches()) {
            throw new UserFacingException("请输入有效的 11 位中国大陆手机号");
        }
        String smsCode = trimToNull(rawCode);
        if (smsCode == null) {
            throw new UserFacingException("请输入短信验证码");
        }
        String uuid = rawUuid == null ? "" : rawUuid.trim();
        boolean verified = smsUtil.verifyCode(mobile, VerificationEnums.LOGIN, uuid, smsCode);
        if (!verified) {
            throw new UserFacingException("短信验证码错误或已过期");
        }
        return bindMemberAndIssueToken(ticket, payload, mobile, rawDistributionId);
    }

    private LoginResult bindMemberAndIssueToken(String ticket, TicketPayload payload, String mobile,
            String rawDistributionId) {
        BoundOutcome outcome = Objects.requireNonNull(tx.execute(status -> {
            Member existing = memberService.findByMobile(mobile);
            boolean isNew = false;
            Member member;
            if (existing != null && !Boolean.TRUE.equals(existing.getDeleteFlag())) {
                assertMemberEnabled(existing);
                member = existing;
            } else {
                isNew = true;
                member = registerNewMember(mobile, payload.openId());
            }
            upsertConnectBinding(member.getId(), UNION_TYPE_MP_OPEN_ID, payload.openId());
            if (trimToNull(payload.unionId()) != null) {
                upsertConnectBinding(member.getId(), UNION_TYPE_UNION_ID, payload.unionId());
            }
            return new BoundOutcome(member, isNew);
        }));

        // 事务提交成功后才销毁一次性绑定票据
        cache.remove(ticketCacheKey(ticket));

        String distId = trimToNull(rawDistributionId);
        if (outcome.newMember() && distId != null && distributionRelationService != null) {
            try {
                distributionRelationService.bindOnScan(distId, outcome.member().getId(), "WECHAT_MP_LOGIN");
            } catch (Exception e) {
                log.warn("Ignored invalid distributionId={} on new MP member {}: {}",
                        distId, outcome.member().getId(), e.getMessage());
            }
        }

        Token token = tokenGenerate.createToken(outcome.member(), false);
        return new LoginResult(
                true,
                false,
                token.getAccessToken(),
                token.getRefreshToken(),
                outcome.member().getId(),
                maskMobile(mobile),
                trimToNull(outcome.member().getNickName()),
                trimToNull(outcome.member().getFace()),
                outcome.newMember());
    }

    private Member findBoundMemberAndBackfill(CodeSession session) {
        String openId = session.openId();
        String unionId = trimToNull(session.unionId());

        String memberIdByOpenId = findConnectedUserId(UNION_TYPE_MP_OPEN_ID, openId);
        if (memberIdByOpenId != null) {
            Member member = memberService.getById(memberIdByOpenId);
            if (member != null && !Boolean.TRUE.equals(member.getDeleteFlag())) {
                assertMemberEnabled(member);
                if (unionId != null) {
                    tx.executeWithoutResult(status -> upsertConnectBinding(member.getId(), UNION_TYPE_UNION_ID, unionId));
                }
                return member;
            }
            // 若关联会员已注销/物理缺失，清理孤儿绑定后走重新绑手机流程
            tx.executeWithoutResult(status -> deleteConnectByUnion(UNION_TYPE_MP_OPEN_ID, openId));
        }

        if (unionId != null) {
            String memberIdByUnionId = findConnectedUserId(UNION_TYPE_UNION_ID, unionId);
            if (memberIdByUnionId == null) {
                memberIdByUnionId = findConnectedUserId(LEGACY_UNION_TYPE_WECHAT, unionId);
            }
            if (memberIdByUnionId != null) {
                Member member = memberService.getById(memberIdByUnionId);
                if (member != null && !Boolean.TRUE.equals(member.getDeleteFlag())) {
                    assertMemberEnabled(member);
                    tx.executeWithoutResult(status -> {
                        upsertConnectBinding(member.getId(), UNION_TYPE_MP_OPEN_ID, openId);
                        upsertConnectBinding(member.getId(), UNION_TYPE_UNION_ID, unionId);
                    });
                    return member;
                }
                tx.executeWithoutResult(status -> deleteConnectByUnion(UNION_TYPE_UNION_ID, unionId));
            }
        }
        return null;
    }

    private String findConnectedUserId(String unionType, String unionId) {
        List<String> ids = jdbc.sql("""
                SELECT user_id FROM li_connect
                WHERE union_type = :unionType AND union_id = :unionId
                ORDER BY create_time DESC, id DESC
                LIMIT 1
                """)
                .param("unionType", unionType)
                .param("unionId", unionId)
                .query(String.class)
                .list();
        return ids.isEmpty() ? null : trimToNull(ids.get(0));
    }

    private void deleteConnectByUnion(String unionType, String unionId) {
        jdbc.sql("DELETE FROM li_connect WHERE union_type = :unionType AND union_id = :unionId")
                .param("unionType", unionType)
                .param("unionId", unionId)
                .update();
    }

    /**
     * 幂等收敛 {@code li_connect} 绑定：确保同一 {@code (user_id, union_type)} 与同一 {@code (union_type, union_id)} 全局最多一行，
     * 避免 {@code WechatPlugin.mpPay} 的 {@code selectOne} 因重复记录报错，同时支持微信号切换手机号登录时平滑换绑。
     */
    private void upsertConnectBinding(String memberId, String unionType, String unionId) {
        jdbc.sql("DELETE FROM li_connect WHERE union_type = :unionType AND union_id = :unionId AND user_id <> :userId")
                .param("unionType", unionType)
                .param("unionId", unionId)
                .param("userId", memberId)
                .update();
        jdbc.sql("DELETE FROM li_connect WHERE union_type = :unionType AND user_id = :userId AND union_id <> :unionId")
                .param("unionType", unionType)
                .param("userId", memberId)
                .param("unionId", unionId)
                .update();

        List<Long> existingIds = jdbc.sql("""
                SELECT id FROM li_connect
                WHERE user_id = :userId AND union_type = :unionType AND union_id = :unionId
                ORDER BY id DESC
                """)
                .param("userId", memberId)
                .param("unionType", unionType)
                .param("unionId", unionId)
                .query(Long.class)
                .list();

        if (existingIds.isEmpty()) {
            jdbc.sql("""
                    INSERT INTO li_connect (id, create_by, create_time, union_id, union_type, user_id)
                    VALUES (:id, :createBy, :createTime, :unionId, :unionType, :userId)
                    """)
                    .param("id", SnowFlake.getId())
                    .param("createBy", memberId)
                    .param("createTime", Timestamp.from(Instant.now()))
                    .param("unionId", unionId)
                    .param("unionType", unionType)
                    .param("userId", memberId)
                    .update();
        } else if (existingIds.size() > 1) {
            Long keepId = existingIds.get(0);
            jdbc.sql("""
                    DELETE FROM li_connect
                    WHERE user_id = :userId AND union_type = :unionType AND union_id = :unionId AND id <> :keepId
                    """)
                    .param("userId", memberId)
                    .param("unionType", unionType)
                    .param("unionId", unionId)
                    .param("keepId", keepId)
                    .update();
        }
    }

    private Member registerNewMember(String mobile, String openId) {
        String candidateUsername = mobile;
        if (memberService.findByUsername(candidateUsername) != null) {
            String suffix = openId.length() > 4 ? openId.substring(openId.length() - 4) : openId;
            candidateUsername = "mp_" + mobile + "_" + suffix;
        }
        ConnectAuthUser authUser = new ConnectAuthUser();
        authUser.setUuid(openId);
        authUser.setUsername(candidateUsername);
        authUser.setPhone(mobile);
        authUser.setNickname("轻游用户" + mobile.substring(Math.max(0, mobile.length() - 4)));
        return memberService.autoRegister(authUser);
    }

    private static void assertMemberEnabled(Member member) {
        // Lilishop 语义：disabled == true 代表启用正常；disabled == false 或 deleteFlag == true 代表禁用/注销
        if (Boolean.FALSE.equals(member.getDisabled()) || Boolean.TRUE.equals(member.getDeleteFlag())) {
            throw new UserFacingException("账号已被禁用");
        }
    }

    private static String requireValidTicketString(String rawTicket) {
        String ticket = trimToNull(rawTicket);
        if (ticket == null) {
            throw new UserFacingException("登录会话已过期，请重新登录");
        }
        return ticket;
    }

    private TicketPayload loadTicketPayload(String ticket) {
        String cacheKey = ticketCacheKey(ticket);
        Object raw = cache.get(cacheKey);
        String json = (raw instanceof String s) ? s : cache.getString(cacheKey);
        if (trimToNull(json) == null) {
            throw new UserFacingException("登录会话已过期，请重新登录");
        }
        try {
            TicketPayload payload = objectMapper.readValue(json, TicketPayload.class);
            if (payload == null || trimToNull(payload.openId()) == null) {
                throw new UserFacingException("登录会话已过期，请重新登录");
            }
            return payload;
        } catch (IOException e) {
            cache.remove(cacheKey);
            throw new UserFacingException("登录会话已过期，请重新登录");
        }
    }

    private String writeTicketPayload(TicketPayload payload) {
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (IOException e) {
            throw new IllegalStateException("序列化绑定票据失败", e);
        }
    }

    static String maskMobile(String mobile) {
        if (mobile == null || mobile.length() < 7) {
            return "";
        }
        return mobile.substring(0, 3) + "****" + mobile.substring(mobile.length() - 4);
    }

    private static String trimToNull(String val) {
        if (val == null) {
            return null;
        }
        String t = val.trim();
        return t.isEmpty() ? null : t;
    }
}
