package com.liroam.shell.mp;

import java.time.Duration;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.liroam.common.web.ApiResult;
import com.liroam.shell.mp.MpAuthService.LoginResult;
import com.liroam.shell.mp.MpAuthService.SessionResult;
import com.liroam.shell.mp.MpPublicConfigService.PublicConfig;

/**
 * 买家端微信小程序登录归并与公共配置接口（挂载于 {@code liroam.web.surface=buyer}）。
 */
@RestController
@RequestMapping("/buyer/liroam/mp")
public class MpBuyerController {

    static final CacheControl PUBLIC_CONFIG_CACHE = CacheControl.maxAge(Duration.ofSeconds(300)).cachePublic();

    public record SessionBody(String loginCode, String code) {
    }

    public record PhoneLoginBody(String sessionTicket, String bindTicket, String phoneCode, String code,
            String distributionId) {
    }

    public record SmsLoginBody(String sessionTicket, String bindTicket, String mobile, String code,
            String distributionId) {
    }

    private final MpAuthService authService;
    private final MpPublicConfigService publicConfigService;

    public MpBuyerController(MpAuthService authService, MpPublicConfigService publicConfigService) {
        this.authService = authService;
        this.publicConfigService = publicConfigService;
    }

    @PostMapping("/auth/session")
    public ApiResult<SessionResult> session(@RequestHeader(value = "uuid", required = false) String uuid,
            @RequestBody(required = false) SessionBody body) {
        SessionBody b = body == null ? new SessionBody(null, null) : body;
        String code = firstNonBlank(b.loginCode(), b.code());
        return ApiResult.ok(authService.establishSession(code));
    }

    @PostMapping("/auth/phone-login")
    public ApiResult<LoginResult> phoneLogin(@RequestHeader(value = "uuid", required = false) String uuid,
            @RequestBody(required = false) PhoneLoginBody body) {
        PhoneLoginBody b = body == null ? new PhoneLoginBody(null, null, null, null, null) : body;
        String ticket = firstNonBlank(b.sessionTicket(), b.bindTicket());
        String phoneCode = firstNonBlank(b.phoneCode(), b.code());
        return ApiResult.ok(authService.phoneLogin(ticket, phoneCode, b.distributionId()));
    }

    @PostMapping("/auth/sms-login")
    public ApiResult<LoginResult> smsLogin(@RequestHeader(value = "uuid", required = false) String uuid,
            @RequestBody(required = false) SmsLoginBody body) {
        SmsLoginBody b = body == null ? new SmsLoginBody(null, null, null, null, null) : body;
        String ticket = firstNonBlank(b.sessionTicket(), b.bindTicket());
        return ApiResult.ok(authService.smsLogin(ticket, b.mobile(), b.code(), uuid, b.distributionId()));
    }

    @GetMapping("/public-config")
    public ResponseEntity<ApiResult<PublicConfig>> publicConfig() {
        return ResponseEntity.ok().cacheControl(PUBLIC_CONFIG_CACHE).body(ApiResult.ok(publicConfigService.read()));
    }

    private static String firstNonBlank(String primary, String fallback) {
        if (primary != null && !primary.isBlank()) {
            return primary;
        }
        return fallback;
    }
}
