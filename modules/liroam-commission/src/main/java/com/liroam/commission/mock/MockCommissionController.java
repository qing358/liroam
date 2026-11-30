package com.liroam.commission.mock;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.liroam.commission.CommissionAccruals;
import com.liroam.commission.CommissionLedger;
import com.liroam.common.safety.Simulated;
import com.liroam.common.web.ApiResult;
import com.liroam.common.web.CurrentActor;

/** dev/test 专用：按需即时触发佣金入账扫描与到期结算，消除开发种子与冒烟验证对分钟级定时器的等待。 */
@Simulated
@RestController
@RequestMapping("/manager/liroam/dev/commission")
public class MockCommissionController {

    private final CurrentActor actor;
    private final CommissionAccruals accruals;
    private final CommissionLedger ledger;

    public MockCommissionController(CurrentActor actor, CommissionAccruals accruals, CommissionLedger ledger) {
        this.actor = actor;
        this.accruals = accruals;
        this.ledger = ledger;
    }

    @PostMapping("/accrue")
    public ApiResult<Integer> accrue(@RequestParam(defaultValue = "200") int limit) {
        actor.requireOperator();
        int clamped = Math.max(1, Math.min(limit, 1000));
        return ApiResult.ok(accruals.runOnce(clamped));
    }

    @PostMapping("/settle")
    public ApiResult<Integer> settle() {
        actor.requireOperator();
        return ApiResult.ok(ledger.settleDue());
    }
}
