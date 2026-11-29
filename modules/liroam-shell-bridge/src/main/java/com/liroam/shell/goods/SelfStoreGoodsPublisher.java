package com.liroam.shell.goods;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.liroam.catalog.CatalogSettings;
import com.liroam.common.money.Fen;
import com.liroam.common.setting.Settings;
import com.liroam.common.web.UserFacingException;
import com.liroam.pricing.catalog.ShellGoodsPublisher;
import com.liroam.shell.security.SelfStoreOperator;

import cn.lili.modules.goods.entity.dos.Goods;
import cn.lili.modules.goods.entity.dos.GoodsSku;
import cn.lili.modules.goods.entity.dto.GoodsOperationDTO;
import cn.lili.modules.goods.entity.enums.GoodsAuthEnum;
import cn.lili.modules.goods.entity.enums.GoodsTypeEnum;
import cn.lili.modules.goods.service.GoodsService;
import cn.lili.modules.goods.service.GoodsSkuService;
import cn.lili.modules.store.entity.dos.Store;
import cn.lili.modules.store.entity.enums.StoreStatusEnum;
import cn.lili.modules.store.service.FreightTemplateService;
import cn.lili.modules.store.service.StoreService;

/**
 * K5 壳实现：以自营店身份走 {@code GoodsService.addGoods}（与商家端发布同一路径，含敏感词过滤、审核开关、规格构建）。
 * 壳 SKU 只有一个「套餐」规格；成本口径在 {@code lr_sku_cost_version}，壳的 cost 字段只为通过壳校验，填售价。
 */
public class SelfStoreGoodsPublisher implements ShellGoodsPublisher {

    static final String SPEC_NAME = "套餐";

    /** 卡能否卖由绑定上下架与供应商决定；壳库存为 0 会被强制下架，所以给足。 */
    static final int SHELL_STOCK = 999_999;

    private final GoodsService goods;
    private final GoodsSkuService skus;
    private final StoreService stores;
    private final FreightTemplateService freight;
    private final Settings settings;

    public SelfStoreGoodsPublisher(GoodsService goods, GoodsSkuService skus, StoreService stores, FreightTemplateService freight, Settings settings) {
        this.goods = goods;
        this.skus = skus;
        this.stores = stores;
        this.freight = freight;
        this.settings = settings;
    }

    @Override
    public Published publish(GoodsListing listing) {
        if (listing.physical() && (listing.freightTemplateId() == null || listing.freightTemplateId().isBlank())) {
            throw new UserFacingException("实体卡须选择运费模板");
        }
        String storeId = configuredStoreId().orElseThrow(() -> new UserFacingException("请先指定自营店"));
        Store store = openSelfStore(storeId).orElseThrow(() -> new UserFacingException("指定的自营店不存在、不是自营店或未营业，请重新指定"));

        GoodsOperationDTO dto = dto(listing);
        String goodsId = SelfStoreOperator.call(store.getId(), store.getStoreName(), () -> goods.addGoods(dto));

        Goods saved = goods.getById(goodsId);
        if (saved == null || !GoodsAuthEnum.PASS.name().equals(saved.getAuthFlag())) {
            throw new UserFacingException("商品进入了审核：请先在商品设置里打开自营商品免审");
        }
        Map<String, String> bySn = skus.getGoodsSkuListByGoodsId(goodsId).stream()
                .collect(Collectors.toMap(GoodsSku::getSn, GoodsSku::getId, (a, b) -> a));
        Map<String, String> ids = new LinkedHashMap<>();
        for (ListingSku sku : listing.skus()) {
            String id = bySn.get(sku.code());
            if (id == null) {
                throw new IllegalStateException("壳商品 " + goodsId + " 缺少编码为 " + sku.code() + " 的 SKU");
            }
            ids.put(sku.code(), id);
        }
        return new Published(goodsId, ids);
    }

    private static GoodsOperationDTO dto(GoodsListing listing) {
        GoodsOperationDTO dto = new GoodsOperationDTO();
        dto.setGoodsName(listing.goodsName());
        dto.setCategoryPath(listing.categoryPath());
        dto.setGoodsType(listing.physical() ? GoodsTypeEnum.PHYSICAL_GOODS.name() : GoodsTypeEnum.VIRTUAL_GOODS.name());
        dto.setTemplateId(listing.physical() ? listing.freightTemplateId() : "0");
        dto.setGoodsUnit("件");
        dto.setRelease(listing.release());
        dto.setRecommend(false);
        dto.setSellingPoint(listing.sellingPoint() == null ? "" : listing.sellingPoint());
        dto.setIntro(listing.intro() == null ? "" : listing.intro());
        dto.setMobileIntro(dto.getIntro());
        dto.setGoodsGalleryList(listing.images() == null ? List.of() : List.copyOf(listing.images()));
        dto.setPrice(Fen.toYuan(listing.skus().stream().mapToLong(ListingSku::priceFen).min().orElse(0)));
        dto.setSkuList(listing.skus().stream().map(s -> sku(s, listing.physical())).toList());
        int stock = listing.skus().isEmpty() ? SHELL_STOCK
                : listing.skus().stream().mapToInt(s -> (Integer) sku(s, listing.physical()).get("quantity")).sum();
        dto.setQuantity(stock);
        return dto;
    }

    private static Map<String, Object> sku(ListingSku s, boolean physical) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put(SPEC_NAME, s.specValue());
        m.put("sn", s.code());
        m.put("price", Fen.toYuan(s.priceFen()));
        m.put("cost", Fen.toYuan(s.priceFen()));
        m.put("quantity", SHELL_STOCK);
        if (physical) {
            m.put("weight", 0);
        }
        return m;
    }

    @Override
    public Optional<StoreRef> selfStore() {
        return configuredStoreId().flatMap(this::openSelfStore).map(s -> new StoreRef(s.getId(), s.getStoreName()));
    }

    @Override
    public List<StoreRef> selfOperatedStores() {
        return stores.list(new QueryWrapper<Store>().eq("self_operated", true).eq("store_disable", StoreStatusEnum.OPEN.name())).stream()
                .map(s -> new StoreRef(s.getId(), s.getStoreName())).toList();
    }

    @Override
    public List<FreightTemplateRef> freightTemplates() {
        return selfStore().map(s -> freight.getFreightTemplateList(s.id()).stream().map(t -> new FreightTemplateRef(t.getId(), t.getName())).toList())
                .orElse(List.of());
    }

    private Optional<String> configuredStoreId() {
        return Optional.ofNullable(settings.get(CatalogSettings.SELF_STORE_ID)).map(String::trim).filter(Predicate.not(String::isEmpty));
    }

    private Optional<Store> openSelfStore(String storeId) {
        return Optional.ofNullable(stores.getById(storeId))
                .filter(s -> Boolean.TRUE.equals(s.getSelfOperated()) && StoreStatusEnum.OPEN.name().equals(s.getStoreDisable()));
    }
}
