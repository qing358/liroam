package com.liroam.pricing.destination;

import com.liroam.pricing.destination.DestinationView.Kind;

import java.util.List;

/**
 * 目的地页（K3）：{@code destination} 按全部在售套餐统计，{@code plans} 为筛选后的结果。
 * {@code regionPlans} 只在国家 / 地区页非空：覆盖该地的区域组 / 全球套餐，按组分块，同样按筛选条件过滤，筛完为空的组不出现。
 */
public record DestinationPlans(DestinationView destination, List<Plan> plans, List<RegionPlans> regionPlans) {

    public DestinationPlans {
        plans = List.copyOf(plans);
        regionPlans = List.copyOf(regionPlans);
    }

    /** 覆盖当前国家 / 地区的一个区域组及其套餐；先区域组后全球，同类按覆盖地数从少到多。 */
    public record RegionPlans(String code, String nameZh, String nameEn, Kind kind, int regionCount, List<String> coveredRegions, List<Plan> plans) {

        public RegionPlans {
            coveredRegions = coveredRegions == null ? List.of() : List.copyOf(coveredRegions);
            plans = List.copyOf(plans);
        }
    }

    /**
     * 一个可买的新卡套餐（壳 SKU）。不含任何供应商信息。
     *
     * @param dataBytes       流量额度，不限量为 null
     * @param form            ESIM / PHYSICAL / SOFT
     * @param hasNumber       含号码
     * @param networks        覆盖地的运营商网络（资费表）
     * @param usageRegionNote 使用区域一句话说明（与商品详情页同一生成器）
     */
    public record Plan(String skuId, String goodsId, String title, int days, Long dataBytes, boolean unlimited, String form, boolean voice,
            boolean sms, boolean kycRequired, boolean hasNumber, long priceFen, List<String> networks, String usageRegionNote) {

        public Plan {
            networks = List.copyOf(networks);
        }
    }
}
