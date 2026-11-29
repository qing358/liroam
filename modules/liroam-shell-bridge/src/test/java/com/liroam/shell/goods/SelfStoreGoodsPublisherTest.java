package com.liroam.shell.goods;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.core.context.SecurityContextHolder;

import com.liroam.catalog.CatalogSettings;
import com.liroam.common.setting.Settings;
import com.liroam.common.web.UserFacingException;
import com.liroam.pricing.catalog.ShellGoodsPublisher.GoodsListing;
import com.liroam.pricing.catalog.ShellGoodsPublisher.ListingSku;
import com.liroam.pricing.catalog.ShellGoodsPublisher.Published;
import com.liroam.pricing.catalog.ShellGoodsPublisher.StoreRef;

import cn.lili.common.security.AuthUser;
import cn.lili.common.security.context.UserContext;
import cn.lili.common.security.enums.UserEnums;
import cn.lili.modules.goods.entity.dos.Goods;
import cn.lili.modules.goods.entity.dos.GoodsSku;
import cn.lili.modules.goods.entity.dto.GoodsOperationDTO;
import cn.lili.modules.goods.service.GoodsService;
import cn.lili.modules.goods.service.GoodsSkuService;
import cn.lili.modules.store.entity.dos.FreightTemplate;
import cn.lili.modules.store.entity.dos.Store;
import cn.lili.modules.store.entity.vos.FreightTemplateVO;
import cn.lili.modules.store.service.FreightTemplateService;
import cn.lili.modules.store.service.StoreService;

/** K5：以自营店身份调壳 {@code GoodsService.addGoods}（壳只认 role=STORE + storeId），按 SKU 编码对回新 SKU；身份用完即恢复。 */
class SelfStoreGoodsPublisherTest {

    private static final String STORE = "S-SELF";

    private final GoodsService goods = mock(GoodsService.class);
    private final GoodsSkuService skus = mock(GoodsSkuService.class);
    private final StoreService stores = mock(StoreService.class);
    private final FreightTemplateService freight = mock(FreightTemplateService.class);
    private final Settings settings = mock(Settings.class);
    private final SelfStoreGoodsPublisher publisher = new SelfStoreGoodsPublisher(goods, skus, stores, freight, settings);
    private final AtomicReference<AuthUser> seenBy = new AtomicReference<>();

    @BeforeEach
    void selfStoreConfigured() {
        when(settings.get(CatalogSettings.SELF_STORE_ID)).thenReturn(STORE);
        when(stores.getById(STORE)).thenReturn(store(STORE, true, "OPEN"));
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    private static Store store(String id, boolean selfOperated, String status) {
        Store s = new Store();
        s.setId(id);
        s.setStoreName("轻游自营");
        s.setSelfOperated(selfOperated);
        s.setStoreDisable(status);
        return s;
    }

    private static GoodsListing esim(boolean release) {
        return new GoodsListing("日本 eSIM", "C1,C2,C3", "扫码即装", "<p>说明</p>", List.of("https://img/1.png"), false, null, release,
                List.of(new ListingSku("LR-1", "7 天 5GB", 2990), new ListingSku("LR-2", "7 天 3GB", 1990)));
    }

    private static GoodsSku shellSku(String id, String sn) {
        GoodsSku s = new GoodsSku();
        s.setId(id);
        s.setSn(sn);
        return s;
    }

    private void shellAccepts(String authFlag) {
        when(goods.addGoods(any(GoodsOperationDTO.class))).thenAnswer(inv -> {
            seenBy.set(UserContext.getCurrentUser());
            return "G-NEW";
        });
        Goods saved = new Goods();
        saved.setId("G-NEW");
        saved.setAuthFlag(authFlag);
        when(goods.getById("G-NEW")).thenReturn(saved);
        when(skus.getGoodsSkuListByGoodsId("G-NEW")).thenReturn(List.of(shellSku("K-2", "LR-2"), shellSku("K-1", "LR-1")));
    }

    @Test
    void publishesAsTheSelfStoreAndMapsSkusBackByCode() {
        shellAccepts("PASS");

        Published p = publisher.publish(esim(true));

        assertThat(p.goodsId()).isEqualTo("G-NEW");
        assertThat(p.skuIdsByCode()).containsExactlyInAnyOrderEntriesOf(Map.of("LR-1", "K-1", "LR-2", "K-2"));
        assertThat(seenBy.get()).extracting(AuthUser::getRole, AuthUser::getStoreId).containsExactly(UserEnums.STORE, STORE);
        assertThat(UserContext.getCurrentUser()).as("身份用完即恢复").isNull();

        ArgumentCaptor<GoodsOperationDTO> dto = ArgumentCaptor.forClass(GoodsOperationDTO.class);
        verify(goods).addGoods(dto.capture());
        GoodsOperationDTO d = dto.getValue();
        assertThat(d).extracting(GoodsOperationDTO::getGoodsType, GoodsOperationDTO::getTemplateId, GoodsOperationDTO::getRelease,
                GoodsOperationDTO::getCategoryPath, GoodsOperationDTO::getPrice, GoodsOperationDTO::getGoodsGalleryList, GoodsOperationDTO::getQuantity)
                .containsExactly("VIRTUAL_GOODS", "0", true, "C1,C2,C3", 19.9, List.of("https://img/1.png"), 2 * 999_999);
        assertThat(d.getSkuList()).hasSize(2);
        Map<String, Object> first = d.getSkuList().get(0);
        assertThat(first).containsEntry("sn", "LR-1").containsEntry("套餐", "7 天 5GB").containsEntry("price", 29.9).containsEntry("cost", 29.9)
                .doesNotContainKey("weight");
        assertThat((Integer) first.get("quantity")).as("壳库存为 0 会被强制下架").isPositive();
    }

    @Test
    void physicalCardsAreShippedGoodsAndNeedAFreightTemplate() {
        shellAccepts("PASS");
        GoodsListing sim = new GoodsListing("日本实体卡", "C1", "插卡即用", "", List.of(), true, "FT-1", false,
                List.of(new ListingSku("LR-1", "7 天 5GB", 4590), new ListingSku("LR-2", "7 天 3GB", 3590)));

        publisher.publish(sim);

        ArgumentCaptor<GoodsOperationDTO> dto = ArgumentCaptor.forClass(GoodsOperationDTO.class);
        verify(goods).addGoods(dto.capture());
        assertThat(dto.getValue()).extracting(GoodsOperationDTO::getGoodsType, GoodsOperationDTO::getTemplateId, GoodsOperationDTO::getRelease)
                .containsExactly("PHYSICAL_GOODS", "FT-1", false);
        assertThat(dto.getValue().getSkuList().get(0)).containsKey("weight");

        GoodsListing noTemplate = new GoodsListing("日本实体卡", "C1", "", "", List.of(), true, " ", false, sim.skus());
        assertThatThrownBy(() -> publisher.publish(noTemplate)).isInstanceOf(UserFacingException.class).hasMessage("实体卡须选择运费模板");
    }

    @Test
    void refusesWithoutAConfiguredOpenSelfOperatedStore() {
        when(settings.get(CatalogSettings.SELF_STORE_ID)).thenReturn("");
        assertThatThrownBy(() -> publisher.publish(esim(false))).isInstanceOf(UserFacingException.class).hasMessage("请先指定自营店");
        assertThat(publisher.selfStore()).isEmpty();

        when(settings.get(CatalogSettings.SELF_STORE_ID)).thenReturn(STORE);
        when(stores.getById(STORE)).thenReturn(store(STORE, false, "OPEN"));
        assertThatThrownBy(() -> publisher.publish(esim(false))).hasMessage("指定的自营店不存在、不是自营店或未营业，请重新指定");
        assertThat(publisher.selfStore()).isEmpty();

        when(stores.getById(STORE)).thenReturn(store(STORE, true, "CLOSED"));
        assertThatThrownBy(() -> publisher.publish(esim(false))).hasMessage("指定的自营店不存在、不是自营店或未营业，请重新指定");

        verify(goods, never()).addGoods(any(GoodsOperationDTO.class));
    }

    @Test
    void goodsThatLandInReviewFailSoTheCallerRollsBack() {
        shellAccepts("TOBEAUDITED");

        assertThatThrownBy(() -> publisher.publish(esim(true))).isInstanceOf(UserFacingException.class)
                .hasMessage("商品进入了审核：请先在商品设置里打开自营商品免审");
    }

    @Test
    void aSkuMissingAfterPublishIsAnInvariantBreak() {
        shellAccepts("PASS");
        when(skus.getGoodsSkuListByGoodsId("G-NEW")).thenReturn(List.of(shellSku("K-1", "LR-1")));

        assertThatThrownBy(() -> publisher.publish(esim(true))).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void listsTheSelfStoreAndItsFreightTemplates() {
        FreightTemplateVO t = new FreightTemplateVO();
        t.setId("FT-1");
        t.setName("包邮");
        when(freight.getFreightTemplateList(STORE)).thenReturn(new ArrayList<>(List.of(t)));

        assertThat(publisher.selfStore()).contains(new StoreRef(STORE, "轻游自营"));
        assertThat(publisher.freightTemplates()).singleElement().satisfies(f -> {
            assertThat(f.id()).isEqualTo("FT-1");
            assertThat(f.name()).isEqualTo("包邮");
        });
        assertThat(FreightTemplate.class).isAssignableFrom(FreightTemplateVO.class);
    }
}
