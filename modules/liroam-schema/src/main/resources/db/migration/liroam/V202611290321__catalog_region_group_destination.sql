-- 买家站目的地（full-dev-plan K3）：区域组同时是「多国 / 全球」目的地，补类型、英文名、搜索别名与大洲筛选标签。
-- 国家 / 地区的英文名与拼音来自 pricing 模块地区字典 regions-zh.txt，不进库。

ALTER TABLE lr_region_group
    ADD COLUMN kind      VARCHAR(16)  NOT NULL DEFAULT 'REGION_GROUP' COMMENT 'REGION_GROUP 多国 / GLOBAL 全球' AFTER name_zh,
    ADD COLUMN name_en   VARCHAR(128) NULL AFTER kind,
    ADD COLUMN aliases   VARCHAR(512) NULL COMMENT '逗号分隔的搜索别名（拼音、英文、俗称）' AFTER name_en,
    ADD COLUMN continent VARCHAR(32)  NULL COMMENT '筛选标签，同 lr_usage_region.continent' AFTER aliases;
