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
}
