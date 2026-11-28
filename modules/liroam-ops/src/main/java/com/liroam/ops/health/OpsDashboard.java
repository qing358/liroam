package com.liroam.ops.health;

import java.util.List;

import com.liroam.common.ops.OpsAlert;
import com.liroam.common.ops.OpsAlerts;
import com.liroam.ops.health.OpsOverview.Backlog;

/**
 * 运营看板（后台首页）的非资金部分：待交码、人工待办取自运维概览的积压，告警取自运营告警，不另算口径。
 * 今日订单 / 实付 / 毛利只经经营毛利接口（另有授权），这里不出任何金额。
 */
public class OpsDashboard {

    public static final List<String> BACKLOG_KEYS = List.of("PENDING_CREDENTIAL", "MANUAL_TASKS");

    public record Dashboard(List<Backlog> backlogs, List<OpsAlert> alerts) {
    }

    private final OpsOverview overview;
    private final OpsAlerts alerts;

    public OpsDashboard(OpsOverview overview, OpsAlerts alerts) {
        this.overview = overview;
        this.alerts = alerts;
    }

    public Dashboard dashboard() {
        return new Dashboard(overview.backlogs(BACKLOG_KEYS), alerts.current());
    }
}
