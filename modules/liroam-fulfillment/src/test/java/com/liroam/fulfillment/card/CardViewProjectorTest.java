package com.liroam.fulfillment.card;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.liroam.common.time.UtcColumns;
import com.liroam.fulfillment.card.CardViewProjector.CardRow;
import com.liroam.fulfillment.card.CardViewProjector.PlanRow;
import com.liroam.fulfillment.state.CardAssetStatus;
import com.liroam.fulfillment.state.CardPlanStatus;

/** 新买家站「我的卡」用量条、剩余天数与订单入口：都由投影给出，前端不再自己算。 */
class CardViewProjectorTest {

    private static final long GB = 1024L * 1024 * 1024;
    private static final Instant NOW = Instant.parse("2026-11-28T13:00:00Z");

    private static CardRow card(CardAssetStatus status, Instant expiresAt, String sourceType, String orderSn) {
        LocalDateTime t = UtcColumns.toColumn(NOW);
        return new CardRow(1, "C-1", "日本 eSIM", "日本", "ESIM", status, false, "3821", "S1", "m1", orderSn,
                expiresAt == null ? null : UtcColumns.toColumn(expiresAt), t, t, t, true, false, false, "NOT_REQUIRED", "NONE", sourceType);
    }

    private static PlanRow plan(long id, CardPlanStatus status, Long remainingBytes, Long quotaBytes) {
        return plan(id, "BASE", status, remainingBytes, quotaBytes);
    }

    private static PlanRow plan(long id, String kind, CardPlanStatus status, Long remainingBytes, Long quotaBytes) {
        return new PlanRow(id, 1, kind, "7 天 5GB", status, remainingBytes, null, quotaBytes, 7, null, null, null, null, null, null, null, null);
    }

    private static CardView view(CardRow card, List<PlanRow> plans) {
        return CardViewProjector.project(card, plans, true, NOW);
    }

    @Test
    void totalAndPercentSumLivePlansAndIgnoreUsedUpOnes() {
        CardView v = view(card(CardAssetStatus.IN_USE, NOW.plus(Duration.ofDays(4)), "SHOP", "O-1"), List.of(
                plan(1, CardPlanStatus.IN_USE, 3 * GB + GB / 5, 5 * GB),
                plan(2, CardPlanStatus.DEPLETED, 0L, 10 * GB)));

        assertThat(v.remainingText()).isEqualTo("3.2 GB");
        assertThat(v.totalText()).isEqualTo("5 GB");
        assertThat(v.remainingPercent()).isEqualTo(64);
        assertThat(v.lowData()).isFalse();
    }

    @Test
    void notSyncedYetCountsTemplateQuotaAsFull() {
        CardView v = view(card(CardAssetStatus.DELIVERED, null, "SHOP", "O-1"), List.of(plan(1, CardPlanStatus.READY, null, 3 * GB)));

        assertThat(v.totalText()).isEqualTo("3 GB");
        assertThat(v.remainingPercent()).isEqualTo(100);
    }

    @Test
    void lowDataBelowTwentyPercentOnlyWhileInUse() {
        List<PlanRow> nearlyEmpty = List.of(plan(1, CardPlanStatus.IN_USE, 6 * GB / 10, 10 * GB));

        CardView inUse = view(card(CardAssetStatus.IN_USE, NOW.plus(Duration.ofDays(9)), "SHOP", "O-1"), nearlyEmpty);
        assertThat(inUse.remainingPercent()).isEqualTo(6);
        assertThat(inUse.lowData()).isTrue();

        CardView suspended = view(card(CardAssetStatus.SUSPENDED, NOW.plus(Duration.ofDays(9)), "SHOP", "O-1"), nearlyEmpty);
        assertThat(suspended.lowData()).isFalse();

        CardView atThreshold = view(card(CardAssetStatus.IN_USE, null, "SHOP", "O-1"), List.of(plan(1, CardPlanStatus.IN_USE, 2 * GB, 10 * GB)));
        assertThat(atThreshold.remainingPercent()).isEqualTo(20);
        assertThat(atThreshold.lowData()).isFalse();
    }

    @Test
    void unlimitedOrNoLivePlanHasNoTotalNorPercent() {
        CardView unlimited = view(card(CardAssetStatus.IN_USE, null, "SHOP", "O-1"), List.of(plan(1, CardPlanStatus.IN_USE, null, null)));
        assertThat(unlimited.remainingText()).isEqualTo("不限量");
        assertThat(unlimited.totalText()).isNull();
        assertThat(unlimited.remainingPercent()).isNull();
        assertThat(unlimited.lowData()).isFalse();

        CardView ended = view(card(CardAssetStatus.EXPIRED, null, "SHOP", "O-1"), List.of(plan(1, CardPlanStatus.EXPIRED, 0L, 5 * GB)));
        assertThat(ended.totalText()).isNull();
        assertThat(ended.remainingPercent()).isNull();
    }

    @Test
    void daysLeftCountsWholeDaysUntilCardExpiry() {
        List<PlanRow> plans = List.of(plan(1, CardPlanStatus.IN_USE, GB, 5 * GB));

        assertThat(view(card(CardAssetStatus.IN_USE, NOW.plus(Duration.ofHours(4 * 24 + 10)), "SHOP", "O-1"), plans).daysLeftText()).isEqualTo("还剩 4 天");
        assertThat(view(card(CardAssetStatus.IN_USE, NOW.plus(Duration.ofHours(5)), "SHOP", "O-1"), plans).daysLeftText()).isEqualTo("不足 1 天");
        assertThat(view(card(CardAssetStatus.IN_USE, NOW.minus(Duration.ofHours(1)), "SHOP", "O-1"), plans).daysLeftText()).isNull();
        assertThat(view(card(CardAssetStatus.DELIVERED, null, "SHOP", "O-1"), plans).daysLeftText()).isNull();
    }

    @Test
    void orderSnAndChannelSourceComeFromTheFulfillmentLine() {
        CardView shop = view(card(CardAssetStatus.IN_USE, null, "SHOP", "O-1"), List.of());
        assertThat(shop.orderSn()).isEqualTo("O-1");
        assertThat(shop.fromChannel()).isFalse();

        CardView channel = view(card(CardAssetStatus.IN_USE, null, "CHANNEL", "JD-9"), List.of());
        assertThat(channel.orderSn()).isEqualTo("JD-9");
        assertThat(channel.fromChannel()).isTrue();
        assertThat(channel.canRefund()).isFalse();
    }

    @Test
    void planViewTellsTopUpsApartFromTheFirstPlan() {
        CardView v = view(card(CardAssetStatus.IN_USE, null, "SHOP", "O-1"), List.of(
                plan(1, "BASE", CardPlanStatus.IN_USE, GB, 5 * GB),
                plan(2, "TOP_UP", CardPlanStatus.READY, null, 3 * GB)));

        assertThat(v.plans()).extracting(CardView.PlanView::topUp).containsExactly(false, true);
    }
}
