package com.liroam.pricing.destination;

import java.util.List;

/**
 * 买家站一个目的地（K3）：国家 / 地区（{@code lr_usage_region}）或区域组 / 全球（{@code lr_region_group}）；只统计可买的新卡套餐。
 *
 * @param code           国家为 ISO 码，区域组为其代码
 * @param fromPriceFen   在售套餐最低壳售价（分）
 * @param regionCount    覆盖的国家 / 地区数：区域组为成员数，单个国家 / 地区为 1
 * @param coveredRegions 多国区域组 / 全球套餐按热门度排序的中文成员名称列表；单个国家 / 地区为空列表
 */
public record DestinationView(String code, String nameZh, String nameEn, List<String> aliases, Kind kind, String continent, long fromPriceFen,
        int planCount, int regionCount, boolean hot, List<String> coveredRegions) {

    public DestinationView {
        aliases = List.copyOf(aliases);
        coveredRegions = coveredRegions == null ? List.of() : List.copyOf(coveredRegions);
    }

    public enum Kind { COUNTRY, REGION_GROUP, GLOBAL }
}
