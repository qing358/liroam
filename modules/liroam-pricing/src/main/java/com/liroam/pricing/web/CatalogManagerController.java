package com.liroam.pricing.web;

import java.util.List;

import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.liroam.catalog.CatalogSettings;
import com.liroam.catalog.SkuBinding.KycGateMode;
import com.liroam.common.setting.SettingScope;
import com.liroam.common.setting.Settings;
import com.liroam.common.web.ApiResult;
import com.liroam.common.web.CurrentActor;
import com.liroam.common.web.UserFacingException;
import com.liroam.pricing.catalog.CatalogAdmin;
import com.liroam.pricing.catalog.CatalogAdmin.CardProductRow;
import com.liroam.pricing.catalog.CatalogAdmin.NewOffering;
import com.liroam.pricing.catalog.CatalogAdmin.NewPlanTemplate;
import com.liroam.pricing.catalog.CatalogAdmin.NewSku;
import com.liroam.pricing.catalog.CatalogAdmin.OfferingRow;
import com.liroam.pricing.catalog.CatalogAdmin.PlanTemplateRow;
import com.liroam.pricing.catalog.CatalogAdmin.SkuRow;
import com.liroam.pricing.catalog.ListingWizard;
import com.liroam.pricing.catalog.ListingWizard.ListingResult;
import com.liroam.pricing.catalog.ListingWizard.NewListing;
import com.liroam.pricing.catalog.ListingWizard.Options;
import com.liroam.pricing.catalog.ListingWizard.PlanOption;
import com.liroam.pricing.catalog.ListingWizard.RegionOption;
import com.liroam.pricing.catalog.ShellSkuDirectory.ShellSkuOption;

/** 后台「旅行卡商品」：卡产品（含号码）、套餐模板、套餐映射、SKU 绑定与上下架，以及旅行卡上架向导（{@code /listing}）。售价仍走 {@code /manager/liroam/sku-bindings/{id}/price}。 */
@RestController
@RequestMapping("/manager/liroam/catalog")
public class CatalogManagerController {

    public record HasNumberRequest(boolean hasNumber) {
    }

    public record SoftRequest(boolean enabled) {
    }

    public record GatesRequest(KycGateMode kycGateMode, boolean numberedGate) {
    }

    public record SelfStoreRequest(String storeId) {
    }

    public record CatalogSettingsView(boolean numberedSkuEnabled) {
    }

    public record CatalogSettingsRequest(Boolean numberedSkuEnabled) {
    }

    private final CurrentActor actor;
    private final CatalogAdmin admin;
    private final ListingWizard wizard;
    private final Settings settings;

    public CatalogManagerController(CurrentActor actor, CatalogAdmin admin, ListingWizard wizard) {
        this(actor, admin, wizard, null);
    }

    public CatalogManagerController(CurrentActor actor, CatalogAdmin admin, ListingWizard wizard, Settings settings) {
        this.actor = actor;
        this.admin = admin;
        this.wizard = wizard;
        this.settings = settings;
    }

    @GetMapping("/settings")
    public ApiResult<CatalogSettingsView> getSettings() {
        actor.requireOperator();
        boolean enabled = settings != null && settings.get(CatalogSettings.NUMBERED_SKU_ENABLED);
        return ApiResult.ok(new CatalogSettingsView(enabled));
    }

    @PutMapping("/settings")
    public ApiResult<CatalogSettingsView> updateSettings(@RequestBody(required = false) CatalogSettingsRequest body) {
        String operator = actor.requireOperator();
        if (body == null || body.numberedSkuEnabled() == null) {
            throw new UserFacingException("请指定号码卡可售开关状态");
        }
        if (settings != null) {
            settings.set(CatalogSettings.NUMBERED_SKU_ENABLED, SettingScope.GLOBAL, body.numberedSkuEnabled(), operator);
        }
        return ApiResult.ok(new CatalogSettingsView(body.numberedSkuEnabled()));
    }

    @GetMapping("/shell-skus")
    public ApiResult<List<ShellSkuOption>> unboundShellSkus() {
        actor.requireOperator();
        return ApiResult.ok(admin.unboundShellSkus());
    }

    @GetMapping("/card-products")
    public ApiResult<List<CardProductRow>> cardProducts() {
        actor.requireOperator();
        return ApiResult.ok(admin.cardProducts());
    }

    @PutMapping("/card-products/{id}/has-number")
    public ApiResult<Void> setHasNumber(@PathVariable long id, @RequestBody HasNumberRequest body) {
        admin.setHasNumber(id, body != null && body.hasNumber(), actor.requireOperator());
        return ApiResult.ok(null);
    }

    @PutMapping("/card-products/{id}/soft")
    public ApiResult<Void> setSoftEnabled(@PathVariable long id, @RequestBody SoftRequest body) {
        admin.setSoftEnabled(id, body != null && body.enabled(), actor.requireOperator());
        return ApiResult.ok(null);
    }

    @GetMapping("/plan-templates")
    public ApiResult<List<PlanTemplateRow>> planTemplates() {
        actor.requireOperator();
        return ApiResult.ok(admin.planTemplates());
    }

    @PostMapping("/plan-templates")
    public ApiResult<Long> createPlanTemplate(@RequestBody NewPlanTemplate body) {
        return ApiResult.ok(admin.createPlanTemplate(body, actor.requireOperator()));
    }

    @GetMapping("/offerings")
    public ApiResult<List<OfferingRow>> offerings() {
        actor.requireOperator();
        return ApiResult.ok(admin.offerings());
    }

    @PostMapping("/offerings")
    public ApiResult<Long> createOffering(@RequestBody NewOffering body) {
        String operator = actor.requireOperator();
        if (body == null) {
            throw new UserFacingException("请填写套餐映射");
        }
        return ApiResult.ok(admin.createOffering(body, operator));
    }

    @GetMapping("/suppliers/{supplierIdOrCode}/upstream-capabilities")
    public ApiResult<com.liroam.supplier.spi.SupplierCatalogPort.CatalogCapabilities> upstreamCapabilities(@PathVariable String supplierIdOrCode) {
        actor.requireOperator();
        return ApiResult.ok(admin.upstreamCapabilities(admin.resolveSupplierId(supplierIdOrCode)));
    }

    @GetMapping("/suppliers/{supplierIdOrCode}/remote-packages")
    public ApiResult<List<com.liroam.supplier.spi.SupplierCatalogPort.RemotePackage>> remotePackages(@PathVariable String supplierIdOrCode) {
        actor.requireOperator();
        return ApiResult.ok(admin.remotePackages(admin.resolveSupplierId(supplierIdOrCode)));
    }

    @GetMapping({"/suppliers/{supplierIdOrCode}/remote-profile-options", "/suppliers/{supplierIdOrCode}/upstream-profile-options"})
    public ApiResult<List<com.liroam.supplier.spi.SupplierCatalogPort.RemoteProfileOption>> remoteProfileOptions(@PathVariable String supplierIdOrCode) {
        actor.requireOperator();
        return ApiResult.ok(admin.remoteProfileOptions(admin.resolveSupplierId(supplierIdOrCode)));
    }

    @PostMapping({"/suppliers/{supplierIdOrCode}/upstream-profile-options", "/suppliers/{supplierIdOrCode}/remote-profile-options"})
    public ApiResult<com.liroam.supplier.spi.SupplierCatalogPort.RemoteProfileOption> createRemoteProfileOption(
            @PathVariable String supplierIdOrCode, @RequestBody CatalogAdmin.CreateRemoteProfileRequest body) {
        return ApiResult.ok(admin.createRemoteProfileOption(admin.resolveSupplierId(supplierIdOrCode), body, actor.requireOperator()));
    }

    @PostMapping({"/suppliers/{supplierIdOrCode}/remote-packages", "/suppliers/{supplierIdOrCode}/upstream-packages"})
    public ApiResult<com.liroam.supplier.spi.SupplierCatalogPort.RemotePackage> createRemotePackage(
            @PathVariable String supplierIdOrCode, @RequestBody CatalogAdmin.CreateRemotePackageRequest body) {
        return ApiResult.ok(admin.createRemotePackage(admin.resolveSupplierId(supplierIdOrCode), body, actor.requireOperator()));
    }

    @GetMapping("/skus")
    public ApiResult<List<SkuRow>> skus() {
        actor.requireOperator();
        return ApiResult.ok(admin.skus());
    }

    @PostMapping("/skus")
    public ApiResult<Long> createSku(@RequestBody NewSku body) {
        return ApiResult.ok(admin.createSku(body, actor.requireOperator()));
    }

    @PutMapping("/skus/{id}/gates")
    public ApiResult<Void> updateGates(@PathVariable long id, @RequestBody GatesRequest body) {
        String operator = actor.requireOperator();
        admin.updateGates(id, body == null ? null : body.kycGateMode(), body != null && body.numberedGate(), operator);
        return ApiResult.ok(null);
    }

    @PostMapping("/skus/{id}/list")
    public ApiResult<Void> list(@PathVariable long id) {
        admin.list(id, actor.requireOperator());
        return ApiResult.ok(null);
    }

    @PostMapping("/skus/{id}/delist")
    public ApiResult<Void> delist(@PathVariable long id) {
        admin.delist(id, actor.requireOperator());
        return ApiResult.ok(null);
    }

    @DeleteMapping("/skus/{id}")
    public ApiResult<Void> delete(@PathVariable long id) {
        admin.delete(id, actor.requireOperator());
        return ApiResult.ok(null);
    }

    @GetMapping("/listing/options")
    public ApiResult<Options> listingOptions() {
        actor.requireOperator();
        return ApiResult.ok(wizard.options());
    }

    @PutMapping("/listing/self-store")
    public ApiResult<Void> setSelfStore(@RequestBody SelfStoreRequest body) {
        wizard.setSelfStore(body == null ? null : body.storeId(), actor.requireOperator());
        return ApiResult.ok(null);
    }

    @GetMapping("/listing/regions")
    public ApiResult<List<RegionOption>> listingRegions(@RequestParam long cardProductId) {
        actor.requireOperator();
        return ApiResult.ok(wizard.regions(cardProductId));
    }

    @GetMapping("/listing/mapped-scopes")
    public ApiResult<List<ListingWizard.MappedScopeOption>> listingMappedScopes(@RequestParam long cardProductId) {
        actor.requireOperator();
        return ApiResult.ok(wizard.mappedScopes(cardProductId));
    }

    @GetMapping("/listing/plans")
    public ApiResult<List<PlanOption>> listingPlans(@RequestParam long cardProductId, @RequestParam(required = false) Long regionId,
            @RequestParam(required = false) Long regionGroupId, @RequestParam(required = false) List<String> regionCodes,
            @RequestParam(required = false) String form, @RequestParam(required = false) List<String> forms) {
        actor.requireOperator();
        return ApiResult.ok(wizard.plans(cardProductId, regionId, regionGroupId, regionCodes, form, forms));
    }

    @PostMapping("/listing")
    public ApiResult<ListingResult> publish(@RequestBody NewListing body) {
        return ApiResult.ok(wizard.publish(body, actor.requireOperator()));
    }
}
