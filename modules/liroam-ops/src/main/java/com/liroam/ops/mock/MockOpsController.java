package com.liroam.ops.mock;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.liroam.common.safety.Simulated;
import com.liroam.common.web.ApiResult;
import com.liroam.common.web.CurrentActor;
import com.liroam.ops.notify.ExpiryReminders;

/** dev/test 专用：按需即时触发到期提醒扫描，供本地种子与联调立即验证站内信与提醒去重。 */
@Simulated
@RestController
@RequestMapping("/manager/liroam/dev/ops")
public class MockOpsController {

    private final CurrentActor actor;
    private final ExpiryReminders reminders;

    public MockOpsController(CurrentActor actor, ExpiryReminders reminders) {
        this.actor = actor;
        this.reminders = reminders;
    }

    @PostMapping("/expiry-reminders/run")
    public ApiResult<Integer> runExpiryReminders() {
        actor.requireOperator();
        return ApiResult.ok(reminders.runOnce());
    }
}
