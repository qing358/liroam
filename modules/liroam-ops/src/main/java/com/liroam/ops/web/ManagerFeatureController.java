package com.liroam.ops.web;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.liroam.common.web.ApiResult;
import com.liroam.common.web.CurrentActor;
import com.liroam.common.web.UserFacingException;
import com.liroam.ops.feature.ShellFeatures;
import com.liroam.ops.feature.ShellFeatures.Feature;

/** 后台「设置 › 功能开关」：列出底座功能开关并切换（立即停放 / 移回菜单，留审计）。 */
@RestController
@RequestMapping("/manager/liroam/features")
public class ManagerFeatureController {

    public record Switch(String featureKey, Boolean enabled) {
    }

    private final CurrentActor actor;
    private final ShellFeatures features;

    public ManagerFeatureController(CurrentActor actor, ShellFeatures features) {
        this.actor = actor;
        this.features = features;
    }

    @GetMapping
    public ApiResult<List<Feature>> list() {
        actor.requireOperator();
        return ApiResult.ok(features.list());
    }

    @PutMapping
    public ApiResult<Feature> set(@RequestBody Switch body) {
        String operator = actor.requireOperator();
        if (body == null || body.featureKey() == null || body.enabled() == null) {
            throw new UserFacingException("请选择功能并给出开或关");
        }
        return ApiResult.ok(features.setEnabled(body.featureKey(), body.enabled(), operator));
    }
}
