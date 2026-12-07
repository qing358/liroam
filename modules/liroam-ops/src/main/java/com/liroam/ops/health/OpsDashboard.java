package com.liroam.ops.health;

import java.util.List;

import org.springframework.jdbc.core.simple.JdbcClient;

import com.liroam.catalog.SupplierAdapterRegistry;
import com.liroam.common.ops.OpsAlert;
import com.liroam.common.ops.OpsAlerts;
import com.liroam.ops.health.OpsOverview.Backlog;
import com.liroam.supplier.spi.Outcome;
import com.liroam.supplier.spi.SupplierAdapter;
import com.liroam.supplier.spi.SupplierCatalogPort;
import com.liroam.supplier.spi.SupplierCatalogPort.UpstreamOverview;

/**
 * 运营看板（后台首页）的非资金部分：待交码、人工待办取自运维概览的积压，告警取自运营告警，不另算口径。
 * 今日订单 / 实付 / 毛利只经经营毛利接口（另有授权），这里不出任何金额。
 * 上游全盘运行与卡状态监控经 {@link #upstreamOverview(String)} 汇总（不含资金字段）。
 */
public class OpsDashboard {

    public static final List<String> BACKLOG_KEYS = List.of("PENDING_CREDENTIAL", "MANUAL_TASKS");

    public record Dashboard(List<Backlog> backlogs, List<OpsAlert> alerts) {
    }

    private final OpsOverview overview;
    private final OpsAlerts alerts;
    private final JdbcClient jdbc;
    private final SupplierAdapterRegistry adapters;

    public OpsDashboard(OpsOverview overview, OpsAlerts alerts) {
        this(overview, alerts, null, null);
    }

    public OpsDashboard(OpsOverview overview, OpsAlerts alerts, JdbcClient jdbc, SupplierAdapterRegistry adapters) {
        this.overview = overview;
        this.alerts = alerts;
        this.jdbc = jdbc;
        this.adapters = adapters;
    }

    public Dashboard dashboard() {
        return new Dashboard(overview.backlogs(BACKLOG_KEYS), alerts.current());
    }

    public UpstreamOverview upstreamOverview(String supplierCode) {
        int remoteTotal = 0;
        int remoteIdle = 0;
        int remoteProvisioned = 0;
        int remoteActivated = 0;
        int remoteSuspended = 0;
        long remoteTotalDataMb = 0L;
        long remoteMonthlyDataMb = 0L;
        long remoteVoiceMinutes = 0L;
        long remoteSmsCount = 0L;
        int remotePackages = 0;

        if (jdbc == null) {
            return UpstreamOverview.EMPTY;
        }

        record SupRow(long id, String code, String adapterKey) {
        }
        String trimmedCode = (supplierCode == null || supplierCode.isBlank()) ? null : supplierCode.strip();
        List<SupRow> suppliers = trimmedCode == null
                ? jdbc.sql("SELECT id, code, adapter_key FROM lr_supplier WHERE enabled = 1 ORDER BY id").query(SupRow.class).list()
                : jdbc.sql("SELECT id, code, adapter_key FROM lr_supplier WHERE LOWER(code) = LOWER(?) OR LOWER(adapter_key) = LOWER(?) ORDER BY id")
                        .params(trimmedCode, trimmedCode).query(SupRow.class).list();

        if (suppliers.isEmpty()) {
            return UpstreamOverview.EMPTY;
        }

        if (adapters != null) {
            java.util.Set<String> visitedAdapterKeys = new java.util.HashSet<>();
            for (SupRow s : suppliers) {
                if (s.adapterKey() == null || s.adapterKey().isBlank()) {
                    continue;
                }
                String normalizedAdapterKey = s.adapterKey().strip().toLowerCase(java.util.Locale.ROOT);
                if (!visitedAdapterKeys.add(normalizedAdapterKey)) {
                    continue;
                }
                var portOpt = adapters.find(s.adapterKey()).flatMap(SupplierAdapter::catalog);
                if (portOpt.isPresent()) {
                    SupplierCatalogPort port = portOpt.get();
                    if (port.fetchUpstreamOverview() instanceof Outcome.Ok<UpstreamOverview>(UpstreamOverview uo)) {
                        remoteTotal += uo.totalCards();
                        remoteIdle += uo.idleCount();
                        remoteProvisioned += uo.provisionedCount();
                        remoteActivated += uo.activatedCount();
                        remoteSuspended += uo.suspendedCount();
                        remoteTotalDataMb += uo.totalDataMb();
                        remoteMonthlyDataMb += uo.monthlyDataMb();
                        remoteVoiceMinutes += uo.totalVoiceMinutes();
                        remoteSmsCount += uo.totalSmsCount();
                        remotePackages += uo.activePackageCount();
                    }
                }
            }
        }

        List<Long> supplierIds = suppliers.stream().map(SupRow::id).toList();
        int localIdle = jdbc.sql("SELECT COUNT(*) FROM lr_card_pool_item WHERE supplier_id IN (:ids) AND status = 'IN_STOCK'")
                .param("ids", supplierIds).query(Integer.class).single();
        int localProvisioned = jdbc.sql("SELECT COUNT(*) FROM lr_card_asset WHERE supplier_id IN (:ids) AND status IN ('PROVISIONED', 'DELIVERED')")
                .param("ids", supplierIds).query(Integer.class).single();
        int localActivated = jdbc.sql("SELECT COUNT(*) FROM lr_card_asset WHERE supplier_id IN (:ids) AND status IN ('IN_USE', 'ACTIVE')")
                .param("ids", supplierIds).query(Integer.class).single();
        int localSuspended = jdbc.sql("SELECT COUNT(*) FROM lr_card_asset WHERE supplier_id IN (:ids) AND status = 'SUSPENDED'")
                .param("ids", supplierIds).query(Integer.class).single();
        int localAssets = jdbc.sql("SELECT COUNT(*) FROM lr_card_asset WHERE supplier_id IN (:ids)")
                .param("ids", supplierIds).query(Integer.class).single();
        int localTotal = localIdle + localAssets;

        long localDataMb = jdbc.sql("""
                SELECT COALESCE(ROUND(SUM(COALESCE(cp.used_bytes, 0)) / 1048576), 0)
                  FROM lr_card_plan cp JOIN lr_card_asset ca ON ca.id = cp.card_asset_id
                 WHERE ca.supplier_id IN (:ids)
                """).param("ids", supplierIds).query(Long.class).single();
        long localVoiceMin = jdbc.sql("""
                SELECT COALESCE(ROUND(SUM(COALESCE(cp.voice_used_seconds, 0)) / 60), 0)
                  FROM lr_card_plan cp JOIN lr_card_asset ca ON ca.id = cp.card_asset_id
                 WHERE ca.supplier_id IN (:ids)
                """).param("ids", supplierIds).query(Long.class).single();
        long localSms = jdbc.sql("""
                SELECT COALESCE(SUM(COALESCE(cp.sms_used, 0)), 0)
                  FROM lr_card_plan cp JOIN lr_card_asset ca ON ca.id = cp.card_asset_id
                 WHERE ca.supplier_id IN (:ids)
                """).param("ids", supplierIds).query(Long.class).single();
        int localPackages = jdbc.sql("""
                SELECT COUNT(DISTINCT upstream_package_code) FROM lr_supplier_offering
                 WHERE supplier_id IN (:ids) AND enabled = 1
                """).param("ids", supplierIds).query(Integer.class).single();

        return new UpstreamOverview(
                Math.max(remoteTotal, localTotal),
                Math.max(remoteIdle, localIdle),
                Math.max(remoteProvisioned, localProvisioned),
                Math.max(remoteActivated, localActivated),
                Math.max(remoteSuspended, localSuspended),
                Math.max(remoteTotalDataMb, localDataMb),
                Math.max(remoteMonthlyDataMb, localDataMb),
                Math.max(remoteVoiceMinutes, localVoiceMin),
                Math.max(remoteSmsCount, localSms),
                Math.max(remotePackages, localPackages));
    }
}
