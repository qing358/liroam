package com.liroam.shell.mp;

import java.io.IOException;
import java.time.Duration;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.liroam.common.web.ApiResult;
import com.liroam.shell.mp.MpAuthService.LoginResult;
import com.liroam.shell.mp.MpAuthService.SessionResult;
import com.liroam.shell.mp.MpProfileService.AvatarContent;
import com.liroam.shell.mp.MpProfileService.MpProfileVO;
import com.liroam.shell.mp.MpProfileService.ProfileBadRequestException;
import com.liroam.shell.mp.MpProfileService.ProfileUnauthorizedException;
import com.liroam.shell.mp.MpPublicConfigService.PublicConfig;

import cn.lili.common.enums.ResultUtil;
import cn.lili.common.vo.ResultMessage;
import jakarta.servlet.http.HttpServletRequest;

/**
 * 买家端微信小程序登录归并与公共配置接口（挂载于 {@code liroam.web.surface=buyer}）。
 */
@RestController
@RequestMapping("/buyer/liroam/mp")
public class MpBuyerController {

    static final CacheControl PUBLIC_CONFIG_CACHE = CacheControl.maxAge(Duration.ofSeconds(300)).cachePublic();
    static final String AVATAR_CACHE_CONTROL = "public, max-age=31536000, immutable";
    static final String HEADER_CONTENT_TYPE_OPTIONS = "X-Content-Type-Options";
    static final String NOSNIFF = "nosniff";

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
    private final MpProfileService profileService;

    public MpBuyerController(MpAuthService authService, MpPublicConfigService publicConfigService) {
        this(authService, publicConfigService, null);
    }

    public MpBuyerController(MpAuthService authService, MpPublicConfigService publicConfigService,
            MpProfileService profileService) {
        this.authService = authService;
        this.publicConfigService = publicConfigService;
        this.profileService = profileService;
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

    @PutMapping("/profile")
    public ResponseEntity<ResultMessage<MpProfileVO>> updateProfile(HttpServletRequest request) throws IOException {
        if (profileService == null) {
            return ResponseEntity.status(HttpStatus.NOT_IMPLEMENTED)
                    .body(ResultUtil.error(501, "会员资料接口未启用"));
        }
        try {
            MpProfileVO updated = profileService.updateProfile(MpProfileRawBodyFilter.extractOrRead(request));
            return ResponseEntity.ok(ResultUtil.data(updated));
        } catch (ProfileUnauthorizedException e) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(ResultUtil.error(401, e.getMessage()));
        } catch (ProfileBadRequestException e) {
            return ResponseEntity.badRequest()
                    .body(ResultUtil.error(400, e.getMessage()));
        }
    }

    @GetMapping("/avatars/{*rawPath}")
    public ResponseEntity<byte[]> avatar(@PathVariable("rawPath") String rawPath) {
        if (profileService == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .header(HEADER_CONTENT_TYPE_OPTIONS, NOSNIFF)
                    .build();
        }
        try {
            AvatarContent avatar = profileService.readAvatar(rawPath);
            if (avatar == null) {
                return ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .header(HEADER_CONTENT_TYPE_OPTIONS, NOSNIFF)
                        .build();
            }
            return ResponseEntity.ok()
                    .contentType(avatar.mediaType())
                    .header(HEADER_CONTENT_TYPE_OPTIONS, NOSNIFF)
                    .header(HttpHeaders.CACHE_CONTROL, AVATAR_CACHE_CONTROL)
                    .body(avatar.bytes());
        } catch (ProfileBadRequestException e) {
            return ResponseEntity.badRequest()
                    .header(HEADER_CONTENT_TYPE_OPTIONS, NOSNIFF)
                    .build();
        }
    }

    private static String firstNonBlank(String primary, String fallback) {
        if (primary != null && !primary.isBlank()) {
            return primary;
        }
        return fallback;
    }
}
