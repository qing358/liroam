package com.liroam.ops.web;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import com.liroam.common.web.ApiResult;
import com.liroam.ops.feature.ShellFeatures;
import com.liroam.ops.feature.ShellFeatures.BuyerView;

/** 买家端读已关闭的功能与对应路由名（匿名可读），老买家端导航、会员中心菜单与路由守卫据此隐藏入口。 */
@RestController
public class BuyerFeatureController {

    private final ShellFeatures features;

    public BuyerFeatureController(ShellFeatures features) {
        this.features = features;
    }

    @GetMapping("/buyer/liroam/features")
    public ApiResult<BuyerView> closed() {
        return ApiResult.ok(features.closed());
    }
}
