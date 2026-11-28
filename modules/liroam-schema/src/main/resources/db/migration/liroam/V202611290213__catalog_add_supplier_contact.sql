-- 后台「商品 › 旅行卡配置 › 供应商」：联系人与结算备注，只给运营看，不进任何买家可见处。

ALTER TABLE lr_supplier
    ADD COLUMN contact_name    VARCHAR(64)   NULL COMMENT '对接人' AFTER rate_limit_per_min,
    ADD COLUMN contact_info    VARCHAR(255)  NULL COMMENT '联系方式（电话、邮箱、群号等）' AFTER contact_name,
    ADD COLUMN settlement_note VARCHAR(1000) NULL COMMENT '结算方式、账期、对账口径等备注' AFTER contact_info;
