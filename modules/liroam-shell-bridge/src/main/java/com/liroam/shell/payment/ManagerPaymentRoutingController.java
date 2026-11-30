package com.liroam.shell.payment;

import java.util.List;
import java.util.Map;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONObject;
import com.liroam.common.web.ApiResult;
import com.liroam.common.web.CurrentActor;
import com.liroam.common.web.PageResult;
import com.liroam.common.web.UserFacingException;
import com.liroam.payment.BuiltInChannels;
import com.liroam.payment.PaymentChannelAdapter.ProbeResult;
import com.liroam.payment.PaymentChannelStore;
import com.liroam.payment.PaymentChannelStore.ChannelConfigView;
import com.liroam.payment.PaymentChannelStore.ChannelUpdateCommand;
import com.liroam.payment.PaymentCoordinator;
import com.liroam.payment.PaymentCoordinator.AttemptAuditQuery;
import com.liroam.payment.PaymentCoordinator.PaymentAttemptAuditView;
import com.liroam.payment.PaymentCoordinator.PaymentRefundAttemptAuditView;
import com.liroam.payment.PaymentCoordinator.RefundAttemptAuditQuery;
import com.liroam.payment.PaymentRoutingService;
import com.liroam.payment.PaymentRoutingService.RouteCellView;
import com.liroam.payment.PaymentRoutingService.RouteUpdateItem;

import cn.lili.modules.system.entity.dos.Setting;
import cn.lili.modules.system.entity.enums.SettingEnum;
import cn.lili.modules.system.service.SettingService;

@RestController
@RequestMapping("/manager/liroam/payment-routing")
public class ManagerPaymentRoutingController {

    public record SaveRoutesRequest(List<RouteUpdateItem> routes) {
    }

    public record UpdateChannelRequest(Boolean enabled, Map<String, String> config, Map<String, String> secrets) {
    }

    private final CurrentActor actor;
    private final PaymentChannelStore channelStore;
    private final PaymentRoutingService routingService;
    private final PaymentCoordinator coordinator;
    private final SettingService settingService;

    public ManagerPaymentRoutingController(
            CurrentActor actor,
            PaymentChannelStore channelStore,
            PaymentRoutingService routingService,
            PaymentCoordinator coordinator) {
        this(actor, channelStore, routingService, coordinator, null);
    }

    public ManagerPaymentRoutingController(
            CurrentActor actor,
            PaymentChannelStore channelStore,
            PaymentRoutingService routingService,
            PaymentCoordinator coordinator,
            SettingService settingService) {
        this.actor = actor;
        this.channelStore = channelStore;
        this.routingService = routingService;
        this.coordinator = coordinator;
        this.settingService = settingService;
    }

    @GetMapping("/channels")
    public ApiResult<List<ChannelConfigView>> listChannels() {
        actor.requireOperator();
        return ApiResult.ok(channelStore.listViews());
    }

    @GetMapping("/channels/{channelCode}")
    public ApiResult<ChannelConfigView> getChannel(@PathVariable String channelCode) {
        actor.requireOperator();
        return ApiResult.ok(channelStore.view(channelCode));
    }

    @PutMapping("/channels/{channelCode}")
    public ApiResult<ChannelConfigView> updateChannel(
            @PathVariable String channelCode,
            @RequestBody(required = false) UpdateChannelRequest body) {
        String operator = actor.requireOperator();
        if (body == null) {
            throw new UserFacingException("通道更新内容不能为空");
        }
        syncShellDirectSettingIfApplicable(channelCode, body.config(), body.secrets());
        ChannelUpdateCommand cmd = new ChannelUpdateCommand(body.enabled(), body.config(), body.secrets());
        return ApiResult.ok(channelStore.saveConfig(channelCode, cmd, operator));
    }

    @PostMapping("/channels/{channelCode}/probe")
    public ApiResult<ProbeResult> probeChannel(@PathVariable String channelCode) {
        String operator = actor.requireOperator();
        return ApiResult.ok(routingService.probeChannel(channelCode, operator));
    }

    @GetMapping("/routes")
    public ApiResult<List<RouteCellView>> listRoutes() {
        actor.requireOperator();
        return ApiResult.ok(routingService.listRouteMatrix());
    }

    @PutMapping("/routes")
    public ApiResult<List<RouteCellView>> saveRoutes(@RequestBody(required = false) SaveRoutesRequest body) {
        String operator = actor.requireOperator();
        if (body == null || body.routes() == null || body.routes().isEmpty()) {
            throw new UserFacingException("路由列表不能为空");
        }
        return ApiResult.ok(routingService.saveRoutes(body.routes(), operator));
    }

    @GetMapping("/attempts")
    public ApiResult<PageResult<PaymentAttemptAuditView>> listAttempts(
            @RequestParam(required = false) String orderSn,
            @RequestParam(required = false) String tradeSn,
            @RequestParam(required = false) String channelCode,
            @RequestParam(required = false) String status,
            @RequestParam(required = false, defaultValue = "1") int current,
            @RequestParam(required = false, defaultValue = "50") int limit) {
        actor.requireOperator();
        return ApiResult.ok(coordinator.listAttemptAudits(
                new AttemptAuditQuery(orderSn, tradeSn, channelCode, status, current, limit)));
    }

    @GetMapping("/refund-attempts")
    public ApiResult<PageResult<PaymentRefundAttemptAuditView>> listRefundAttempts(
            @RequestParam(required = false) String orderSn,
            @RequestParam(required = false) String afterSaleSn,
            @RequestParam(required = false) String channelCode,
            @RequestParam(required = false) String status,
            @RequestParam(required = false, defaultValue = "1") int current,
            @RequestParam(required = false, defaultValue = "50") int limit) {
        actor.requireOperator();
        return ApiResult.ok(coordinator.listRefundAttemptAudits(
                new RefundAttemptAuditQuery(orderSn, afterSaleSn, channelCode, status, current, limit)));
    }

    private void syncShellDirectSettingIfApplicable(
            String channelCode,
            Map<String, String> config,
            Map<String, String> secrets) {
        if (settingService == null || channelCode == null) {
            return;
        }
        String settingKey = BuiltInChannels.WECHAT_DIRECT.equalsIgnoreCase(channelCode)
                ? SettingEnum.WECHAT_PAYMENT.name()
                : (BuiltInChannels.ALIPAY_DIRECT.equalsIgnoreCase(channelCode) ? SettingEnum.ALIPAY_PAYMENT.name() : null);
        if (settingKey == null) {
            return;
        }
        boolean hasUpdates = (config != null && !config.isEmpty()) || (secrets != null && !secrets.isEmpty());
        if (!hasUpdates) {
            return;
        }

        Setting existing = settingService.get(settingKey);
        JSONObject parsed = existing != null && existing.getSettingValue() != null && !existing.getSettingValue().isBlank()
                ? JSON.parseObject(existing.getSettingValue())
                : null;
        final JSONObject merged = parsed != null ? parsed : new JSONObject();
        if (config != null) {
            config.forEach((k, v) -> {
                if (k != null && v != null && !v.isBlank()) {
                    merged.put(k, v.trim());
                }
            });
        }
        if (secrets != null) {
            secrets.forEach((k, v) -> {
                if (k != null && v != null && !v.isBlank()) {
                    merged.put(k, v.trim());
                    if ("apiv3Key".equals(k)) {
                        merged.put("apiKey3", v.trim());
                    } else if ("privateKey".equals(k) || "privateKeyPem".equals(k)) {
                        if (SettingEnum.WECHAT_PAYMENT.name().equals(settingKey)) {
                            merged.put("apiclientKey", v.trim());
                        } else {
                            merged.put("privateKey", v.trim());
                        }
                    }
                }
            });
        }
        Setting toSave = existing != null ? existing : new Setting();
        toSave.setId(settingKey);
        toSave.setSettingValue(merged.toJSONString());
        settingService.saveUpdate(toSave);
    }
}
