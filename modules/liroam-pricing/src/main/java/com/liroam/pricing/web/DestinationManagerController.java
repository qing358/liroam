package com.liroam.pricing.web;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.liroam.common.web.ApiResult;
import com.liroam.common.web.CurrentActor;
import com.liroam.common.web.UserFacingException;
import com.liroam.pricing.destination.DestinationAdmin;
import com.liroam.pricing.destination.DestinationAdmin.GroupForm;
import com.liroam.pricing.destination.DestinationAdmin.GroupView;
import com.liroam.pricing.destination.DestinationAdmin.HotDestination;
import com.liroam.pricing.destination.DestinationAdmin.RegionOption;

/** 后台「旅行卡配置 › 目的地」：区域组与热门目的地；买家侧读 {@code /buyer/liroam/destinations}（K3）。 */
@RestController
@RequestMapping("/manager/liroam/destinations")
public class DestinationManagerController {

    public record HotRequest(List<String> codes) {
    }

    private final CurrentActor actor;
    private final DestinationAdmin admin;

    public DestinationManagerController(CurrentActor actor, DestinationAdmin admin) {
        this.actor = actor;
        this.admin = admin;
    }

    @GetMapping("/regions")
    public ApiResult<List<RegionOption>> regions() {
        actor.requireOperator();
        return ApiResult.ok(admin.regions());
    }

    @GetMapping("/groups")
    public ApiResult<List<GroupView>> groups() {
        actor.requireOperator();
        return ApiResult.ok(admin.groups());
    }

    @PostMapping("/groups")
    public ApiResult<GroupView> createGroup(@RequestBody(required = false) GroupForm body) {
        return ApiResult.ok(admin.createGroup(body, actor.requireOperator()));
    }

    @PutMapping("/groups/{id}")
    public ApiResult<GroupView> updateGroup(@PathVariable long id, @RequestBody(required = false) GroupForm body) {
        return ApiResult.ok(admin.updateGroup(id, body, actor.requireOperator()));
    }

    @GetMapping("/hot")
    public ApiResult<List<HotDestination>> hot() {
        actor.requireOperator();
        return ApiResult.ok(admin.hot());
    }

    @PutMapping("/hot")
    public ApiResult<List<HotDestination>> setHot(@RequestBody(required = false) HotRequest body) {
        if (body == null || body.codes() == null) {
            throw new UserFacingException("请提交热门目的地列表");
        }
        return ApiResult.ok(admin.setHot(body.codes(), actor.requireOperator()));
    }
}
