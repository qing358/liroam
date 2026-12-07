package com.liroam.ops.web;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.liroam.common.web.ApiResult;
import com.liroam.common.web.CurrentActor;
import com.liroam.ops.health.OpsDashboard;
import com.liroam.ops.health.OpsDashboard.Dashboard;
import com.liroam.ops.health.OpsOverview;
import com.liroam.ops.health.OpsOverview.Overview;
import com.liroam.ops.keys.DataKeyRotation;
import com.liroam.ops.keys.DataKeyRotation.ResealResult;
import com.liroam.ops.keys.DataKeyRotation.Status;

/** 后台「运维概览」：容量与积压、数据密钥版本分布与分批重加密；首页运营看板的待办与告警。 */
@RestController
@RequestMapping("/manager/liroam/ops")
public class ManagerOpsHealthController {

    public record ResealBody(Integer batchSize) {
    }

    private final CurrentActor actor;
    private final OpsOverview overview;
    private final DataKeyRotation keys;
    private final OpsDashboard dashboard;

    public ManagerOpsHealthController(CurrentActor actor, OpsOverview overview, DataKeyRotation keys, OpsDashboard dashboard) {
        this.actor = actor;
        this.overview = overview;
        this.keys = keys;
        this.dashboard = dashboard;
    }

    /** 不含金额：只授「运营看板」的角色也能看；资金数字走 {@code /manager/liroam/reports/overview}。 */
    @GetMapping("/dashboard")
    public ApiResult<Dashboard> dashboard() {
        actor.requireOperator();
        return ApiResult.ok(dashboard.dashboard());
    }

    @GetMapping("/upstream-overview")
    public ApiResult<com.liroam.supplier.spi.SupplierCatalogPort.UpstreamOverview> upstreamOverview(
            @org.springframework.web.bind.annotation.RequestParam(required = false) String supplierCode) {
        actor.requireOperator();
        return ApiResult.ok(dashboard.upstreamOverview(supplierCode));
    }

    @GetMapping("/overview")
    public ApiResult<Overview> overview() {
        actor.requireOperator();
        return ApiResult.ok(overview.overview());
    }

    @GetMapping("/data-keys")
    public ApiResult<Status> dataKeys() {
        actor.requireOperator();
        return ApiResult.ok(keys.status());
    }

    @PostMapping("/data-keys/reseal")
    public ApiResult<ResealResult> reseal(@RequestBody(required = false) ResealBody body) {
        String operator = actor.requireOperator();
        return ApiResult.ok(keys.reseal(body == null || body.batchSize() == null ? 200 : body.batchSize(), operator));
    }
}
