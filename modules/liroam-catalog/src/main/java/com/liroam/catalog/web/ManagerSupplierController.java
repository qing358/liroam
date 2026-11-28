package com.liroam.catalog.web;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.liroam.catalog.SupplierAdmin;
import com.liroam.catalog.SupplierAdmin.AdapterOption;
import com.liroam.catalog.SupplierAdmin.AdapterSwitch;
import com.liroam.catalog.SupplierAdmin.NewSupplier;
import com.liroam.catalog.SupplierAdmin.SupplierProfile;
import com.liroam.catalog.SupplierAdmin.SupplierStatus;
import com.liroam.catalog.SupplierAdmin.SupplierView;
import com.liroam.common.web.ApiResult;
import com.liroam.common.web.CurrentActor;

/** 后台「商品 › 旅行卡配置 › 供应商」。 */
@RestController
@RequestMapping("/manager/liroam/suppliers")
public class ManagerSupplierController {

    private final CurrentActor actor;
    private final SupplierAdmin admin;

    public ManagerSupplierController(CurrentActor actor, SupplierAdmin admin) {
        this.actor = actor;
        this.admin = admin;
    }

    @GetMapping
    public ApiResult<List<SupplierView>> list() {
        actor.requireOperator();
        return ApiResult.ok(admin.list());
    }

    @GetMapping("/adapters")
    public ApiResult<List<AdapterOption>> adapters() {
        actor.requireOperator();
        return ApiResult.ok(admin.adapterOptions());
    }

    @PostMapping
    public ApiResult<SupplierView> create(@RequestBody(required = false) NewSupplier body) {
        return ApiResult.ok(admin.create(body, actor.requireOperator()));
    }

    @PutMapping("/{id}")
    public ApiResult<SupplierView> updateProfile(@PathVariable long id, @RequestBody(required = false) SupplierProfile body) {
        return ApiResult.ok(admin.updateProfile(id, body, actor.requireOperator()));
    }

    @PutMapping("/{id}/status")
    public ApiResult<SupplierView> updateStatus(@PathVariable long id, @RequestBody(required = false) SupplierStatus body) {
        return ApiResult.ok(admin.updateStatus(id, body, actor.requireOperator()));
    }

    @PutMapping("/{id}/adapter")
    public ApiResult<SupplierView> switchAdapter(@PathVariable long id, @RequestBody(required = false) AdapterSwitch body) {
        return ApiResult.ok(admin.switchAdapter(id, body, actor.requireOperator()));
    }
}
