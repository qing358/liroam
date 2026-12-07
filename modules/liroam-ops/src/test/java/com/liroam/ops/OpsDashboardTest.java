package com.liroam.ops;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.RecordComponent;
import java.util.Arrays;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.liroam.common.ops.OpsAlerts;
import com.liroam.ops.health.OpsDashboard;
import com.liroam.ops.health.OpsDashboard.Dashboard;
import com.liroam.ops.health.OpsOverview;
import com.liroam.ops.health.OpsOverview.Backlog;

/** 运营看板（后台首页）的非资金部分：待交码、人工待办与当前告警，数字与「运维概览」「运营告警」同一出口；资金数字不从这里出。 */
class OpsDashboardTest {

    private static OpsFixture f;

    @BeforeAll
    static void start() {
        f = OpsFixture.start("ops_dashboard");
    }

    @AfterAll
    static void stop() {
        f.close();
    }

    @BeforeEach
    void reset() {
        f.reset();
    }

    @Test
    void sameFiguresAsOverviewAndAlerts() {
        f.h.importPoolA(2, false);
        f.h.acceptCard("O-1", f.h.catalog.skuANew, "m1");
        f.h.acceptCard("O-2", f.h.catalog.skuANew, "m2");
        f.h.drain();
        f.h.jdbc.update("INSERT INTO lr_manual_task (kind, ref_type, ref_id, status, note) VALUES ('CREDENTIAL_TIMEOUT', 'CARD', '9', 'OPEN', 'n')");

        Dashboard d = f.bean(OpsDashboard.class).dashboard();

        assertThat(d.backlogs()).extracting(Backlog::key).containsExactly("PENDING_CREDENTIAL", "MANUAL_TASKS");
        assertThat(d.backlogs()).extracting(Backlog::count).containsExactly(2L, 1L);
        assertThat(f.bean(OpsOverview.class).overview().backlogs()).as("与运维概览同一份积压").containsAll(d.backlogs());
        assertThat(d.alerts()).as("与运营告警同一份").isEqualTo(f.bean(OpsAlerts.class).current())
                .extracting(a -> a.code()).contains("CREDENTIAL_TIMEOUT");
    }

    @Test
    void carriesNoMoneyFigures() {
        assertThat(Arrays.stream(Dashboard.class.getRecordComponents()).map(RecordComponent::getName))
                .as("看板授权不含资金，资金只经经营毛利接口").noneMatch(n -> n.toLowerCase().endsWith("fen"))
                .containsExactlyInAnyOrder("backlogs", "alerts");
    }

    @Test
    void upstreamOverviewAggregatesRemoteCatalogPortAndLocalCardFallback() throws Exception {
        f.h.importPoolA(3, false);
        f.h.acceptCard("O-UP-1", f.h.catalog.skuANew, "m1");
        f.h.drain();

        var ov = f.bean(OpsDashboard.class).upstreamOverview(null);
        assertThat(ov).isNotNull();
        assertThat(ov.totalCards()).isGreaterThanOrEqualTo(3);
        assertThat(ov.idleCount()).isGreaterThanOrEqualTo(2);

        var actor = new com.liroam.common.web.CurrentActor() {
            @Override
            public String requireMemberId() {
                return "m1";
            }

            @Override
            public String requireOperator() {
                return "op1";
            }
        };
        var controller = new com.liroam.ops.web.ManagerOpsHealthController(
                actor,
                f.bean(OpsOverview.class),
                f.bean(com.liroam.ops.keys.DataKeyRotation.class),
                f.bean(OpsDashboard.class));
        var mvc = org.springframework.test.web.servlet.setup.MockMvcBuilders
                .standaloneSetup(controller)
                .build();
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/manager/liroam/ops/upstream-overview"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.success").value(true))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.result.totalCards").isNumber())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.result.idleCount").isNumber())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.result.activatedCount").isNumber());
    }

    @Test
    void upstreamOverviewDoesNotDoubleCountWhenMultipleSuppliersShareSameAdapterKey() {
        // 模拟两行启用供应商（SUP_A 与 SUP_B）绑定同一个 adapter_key（如 quadcell）
        f.h.jdbc.update("UPDATE lr_supplier SET adapter_key = 'shared-quadcell', enabled = 1 WHERE id IN (?, ?)",
                f.h.catalog.supplierA, f.h.catalog.supplierB);

        var fixedOverview = new com.liroam.supplier.spi.SupplierCatalogPort.UpstreamOverview(
                100, 97, 3, 0, 0, 0L, 0L, 0L, 0L, 5);
        var catalogPort = new com.liroam.supplier.spi.SupplierCatalogPort() {
            @Override
            public CatalogCapabilities catalogCapabilities() {
                return CatalogCapabilities.NONE;
            }

            @Override
            public com.liroam.supplier.spi.Outcome<java.util.List<RemotePackage>> listPackages() {
                return com.liroam.supplier.spi.Outcome.ok(java.util.List.of());
            }

            @Override
            public com.liroam.supplier.spi.Outcome<java.util.List<RemoteProfileOption>> listProfileOptions() {
                return com.liroam.supplier.spi.Outcome.ok(java.util.List.of());
            }

            @Override
            public com.liroam.supplier.spi.Outcome<RemotePackage> createPackage(CreatePackageSpec spec) {
                return com.liroam.supplier.spi.Outcome.rejected("UNSUPPORTED", "n/a");
            }

            @Override
            public com.liroam.supplier.spi.Outcome<java.util.List<RemoteIdleCard>> listIdleCards() {
                return com.liroam.supplier.spi.Outcome.ok(java.util.List.of());
            }

            @Override
            public com.liroam.supplier.spi.Outcome<UpstreamOverview> fetchUpstreamOverview() {
                return com.liroam.supplier.spi.Outcome.ok(fixedOverview);
            }
        };
        var sharedAdapter = new com.liroam.supplier.spi.SupplierAdapter() {
            @Override
            public com.liroam.supplier.spi.SupplierCapabilities capabilities() {
                return null;
            }

            @Override
            public java.util.Optional<com.liroam.supplier.spi.SupplierCatalogPort> catalog() {
                return java.util.Optional.of(catalogPort);
            }

            @Override
            public com.liroam.supplier.spi.Outcome<com.liroam.supplier.spi.ProvisionResult> provision(com.liroam.supplier.spi.ProvisionCommand command) {
                return com.liroam.supplier.spi.Outcome.rejected("UNSUPPORTED", "n/a");
            }

            @Override
            public com.liroam.supplier.spi.Outcome<com.liroam.supplier.spi.CredentialResult> fetchCredential(com.liroam.supplier.spi.CardRef card) {
                return com.liroam.supplier.spi.Outcome.rejected("UNSUPPORTED", "n/a");
            }

            @Override
            public com.liroam.supplier.spi.Outcome<com.liroam.supplier.spi.UsageSnapshot> queryUsage(com.liroam.supplier.spi.CardRef card) {
                return com.liroam.supplier.spi.Outcome.rejected("UNSUPPORTED", "n/a");
            }

            @Override
            public com.liroam.supplier.spi.Outcome<com.liroam.supplier.spi.TopUpResult> addPlan(com.liroam.supplier.spi.TopUpCommand command) {
                return com.liroam.supplier.spi.Outcome.rejected("UNSUPPORTED", "n/a");
            }

            @Override
            public com.liroam.supplier.spi.Outcome<com.liroam.supplier.spi.StatusResult> changeStatus(com.liroam.supplier.spi.StatusCommand command) {
                return com.liroam.supplier.spi.Outcome.rejected("UNSUPPORTED", "n/a");
            }

            @Override
            public com.liroam.supplier.spi.Outcome<com.liroam.supplier.spi.LookupResult> lookup(com.liroam.supplier.spi.LookupQuery query) {
                return com.liroam.supplier.spi.Outcome.rejected("UNSUPPORTED", "n/a");
            }
        };

        var registry = new com.liroam.catalog.SupplierAdapterRegistry(
                java.util.Map.of("shared-quadcell", sharedAdapter), java.util.Set.of(), false);
        var jdbcClient = org.springframework.jdbc.core.simple.JdbcClient.create(f.h.jdbc);
        var dashboard = new OpsDashboard(f.bean(OpsOverview.class), f.bean(OpsAlerts.class), jdbcClient, registry);

        var result = dashboard.upstreamOverview(null);
        assertThat(result.totalCards()).as("同 adapter_key 不得翻倍累加").isEqualTo(100);
        assertThat(result.idleCount()).isEqualTo(97);
        assertThat(result.provisionedCount()).isEqualTo(3);
        assertThat(result.activePackageCount()).isEqualTo(5);
    }
}
