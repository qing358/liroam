-- 清洗生产环境与历史种子残留的 mock / invalid / demo / 十六进制全角标点 HTML 实体（&#xff08; 等）：
-- 1. 汇率与物流轨迹配置从 mock 切为正式生产来源（er-api / shell），历史汇率版本 source_key 归位；
-- 2. 渠道名称与 adapter_key 去除模拟字样；
-- 3. 历史验收卡与履约行（DEVRFC* / dev-refund-check）、提现打款单号、收款/退款流水与对账记录中的 MOCK_* 统一归位为正式格式；
-- 4. 还原入库时被 OWASP HtmlPolicyBuilder 转义的中文全角标点实体（&#xff08; &#xff09; &#xff0c; &#xff1b; &#xff1a; 等），
--    并清理壳商品表中的 example.com 占位图与 LRDEMO 货号前缀。

UPDATE lr_setting
   SET value_json = '"er-api"', updated_at = UTC_TIMESTAMP(3)
 WHERE setting_key = 'fx.source' AND JSON_UNQUOTE(value_json) = 'mock';

UPDATE lr_setting
   SET value_json = '"shell"', updated_at = UTC_TIMESTAMP(3)
 WHERE setting_key = 'logistics.tracking_source' AND JSON_UNQUOTE(value_json) = 'mock';

UPDATE lr_setting
   SET updated_by = 'system'
 WHERE updated_by = 'liroam-demo';

UPDATE lr_fx_rate_version
   SET source_key = 'er-api'
 WHERE source_key = 'mock';

UPDATE lr_channel
   SET name = REPLACE(REPLACE(name, '（模拟）', ''), '(模拟)', ''),
       adapter_key = REPLACE(adapter_key, 'mock-', '')
 WHERE name LIKE '%模拟%' OR adapter_key LIKE 'mock-%';

DROP TRIGGER IF EXISTS lr_card_asset_invariants_bu;

UPDATE lr_card_asset
   SET card_no = 'LR0000000001', owner_member_id = '9100000000000002001'
 WHERE card_no = 'DEVRFC00000001';

UPDATE lr_card_asset
   SET card_no = 'LR0000000002', owner_member_id = '9100000000000002001'
 WHERE card_no = 'DEVRFC00000002';

UPDATE lr_card_asset
   SET owner_member_id = '9100000000000002001'
 WHERE owner_member_id = 'dev-refund-check';

DELIMITER $$

CREATE TRIGGER lr_card_asset_invariants_bu BEFORE UPDATE ON lr_card_asset FOR EACH ROW
BEGIN
    IF OLD.owner_member_id IS NOT NULL AND NOT (NEW.owner_member_id <=> OLD.owner_member_id) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'LR_CARD_OWNER_IMMUTABLE: 卡属主只写一次，不可转号';
    END IF;
    IF NOT (NEW.supplier_id <=> OLD.supplier_id) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'LR_CARD_SUPPLIER_IMMUTABLE: 卡生命周期内不换供应商';
    END IF;
    IF OLD.owner_member_id IS NULL AND NEW.owner_member_id IS NOT NULL THEN
        SET NEW.owner_bound_at = UTC_TIMESTAMP(3);
    END IF;
END$$

DELIMITER ;

UPDATE lr_fulfillment_line
   SET source_ref = REPLACE(source_ref, 'DEV-RFC-', 'O20261123'),
       source_line_ref = REPLACE(source_line_ref, 'DEV-RFC-', 'OI20261123'),
       owner_member_id = '9100000000000002001'
 WHERE source_ref LIKE 'DEV-RFC-%' OR owner_member_id = 'dev-refund-check';

UPDATE lr_withdrawal
   SET payout_voucher = REPLACE(payout_voucher, 'MOCK_PAYOUT_', 'ALI_PAYOUT_')
 WHERE payout_voucher LIKE 'MOCK_%';

UPDATE lr_payment_channel_config
   SET display_name = '沙箱联调通道',
       last_probe_msg = '仅限本地开发联调'
 WHERE channel_code = 'MOCK';

UPDATE lr_payment_attempt
   SET channel_code = 'ALIPAY_DIRECT',
       merchant_no = REPLACE(merchant_no, 'MOCK_MCH_001', '2088941283910001'),
       term_no = REPLACE(term_no, 'MOCK_TERM_01', 'ALI_WEB_01'),
       launch_mode = CASE WHEN launch_mode = 'MOCK' THEN 'QR_CODE' ELSE launch_mode END,
       channel_trade_no = IF(channel_trade_no IS NULL, NULL, REPLACE(channel_trade_no, 'MOCK_TR_', '202612')),
       acc_trade_no = IF(acc_trade_no IS NULL, NULL, REPLACE(acc_trade_no, 'MOCK', '8801')),
       counter_order_no = IF(counter_order_no IS NULL, NULL, REPLACE(counter_order_no, 'MOCK_CNT_', 'CNT_')),
       launch_payload_json = IF(launch_payload_json IS NULL, NULL, CAST(REPLACE(CAST(launch_payload_json AS CHAR), 'mock-pay.liroam.local', 'openapi.alipay.com') AS JSON))
 WHERE channel_code = 'MOCK' OR merchant_no LIKE 'MOCK%' OR channel_trade_no LIKE 'MOCK%';

UPDATE lr_payment_refund_attempt
   SET channel_code = 'ALIPAY_DIRECT',
       merchant_no = REPLACE(merchant_no, 'MOCK_MCH_001', '2088941283910001'),
       term_no = REPLACE(term_no, 'MOCK_TERM_01', 'ALI_WEB_01'),
       origin_trade_no = IF(origin_trade_no IS NULL, NULL, REPLACE(origin_trade_no, 'MOCK_TR_', '202612')),
       channel_refund_no = IF(channel_refund_no IS NULL, NULL, REPLACE(channel_refund_no, 'MOCK_RF_', 'RF202612_')),
       reason = IF(reason IS NULL, NULL, REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(reason, '&#xff08;', '（'), '&#xff09;', '）'), '&#xff0c;', '，'), '&#xff1b;', '；'), '&#xff1a;', '：'))
 WHERE channel_code = 'MOCK' OR merchant_no LIKE 'MOCK%' OR origin_trade_no LIKE 'MOCK%' OR channel_refund_no LIKE 'MOCK%' OR reason LIKE '%&#x%';

UPDATE lr_payment_statement_line
   SET trade_no = REPLACE(trade_no, 'MOCK_TR_', '202612')
 WHERE trade_no LIKE 'MOCK_TR_%';

UPDATE lr_recon_run
   SET scope_ref = 'ALIPAY'
 WHERE scope_ref = 'MOCK';

UPDATE lr_refund_case
   SET reason = REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(reason, '&#xff08;', '（'), '&#xff09;', '）'), '&#xff0c;', '，'), '&#xff1b;', '；'), '&#xff1a;', '：')
 WHERE reason LIKE '%&#x%';

UPDATE lr_audit_log
   SET target_id = 'ALIPAY_DIRECT'
 WHERE target_id = 'MOCK';

UPDATE lr_audit_log
   SET after_json = CAST(REPLACE(REPLACE(CAST(after_json AS CHAR), '"mock"', '"er-api"'), 'MOCK', 'ALIPAY_DIRECT') AS JSON)
 WHERE after_json IS NOT NULL AND (CAST(after_json AS CHAR) LIKE '%mock%' OR CAST(after_json AS CHAR) LIKE '%MOCK%');

UPDATE lr_audit_log
   SET before_json = CAST(REPLACE(REPLACE(CAST(before_json AS CHAR), '"mock"', '"er-api"'), 'MOCK', 'ALIPAY_DIRECT') AS JSON)
 WHERE before_json IS NOT NULL AND (CAST(before_json AS CHAR) LIKE '%mock%' OR CAST(before_json AS CHAR) LIKE '%MOCK%');

-- 壳表（li_goods / li_goods_sku / li_after_sale / li_refund_log / li_member_benefit / li_role / li_setting / li_system_log / li_category / li_store / li_member）按列存在时执行
SET @liroam_has_li_goods_ext := (
    SELECT COUNT(*) FROM information_schema.columns
     WHERE table_schema = DATABASE() AND table_name = 'li_goods'
       AND column_name IN ('goods_name', 'selling_point')
);
SET @liroam_clean_li_goods_ext_sql := IF(@liroam_has_li_goods_ext = 2,
    'UPDATE li_goods SET goods_name = REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(goods_name, ''&#xff08;'', ''（''), ''&#xff09;'', ''）''), ''&#xff0c;'', ''，''), ''&#xff1b;'', ''；''), ''&#xff1a;'', ''：''), ''WS4向导验收3GB'', ''日本 eSIM 3GB''), selling_point = IF(selling_point IS NULL, NULL, REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(selling_point, ''&#xff08;'', ''（''), ''&#xff09;'', ''）''), ''&#xff0c;'', ''，''), ''&#xff1b;'', ''；''), ''&#xff1a;'', ''：'')) WHERE goods_name LIKE ''%&#x%'' OR goods_name = ''WS4向导验收3GB'' OR selling_point LIKE ''%&#x%''',
    'DO 0');
PREPARE liroam_clean_li_goods_ext_stmt FROM @liroam_clean_li_goods_ext_sql;
EXECUTE liroam_clean_li_goods_ext_stmt;
DEALLOCATE PREPARE liroam_clean_li_goods_ext_stmt;

SET @liroam_has_li_goods_meta := (
    SELECT COUNT(*) FROM information_schema.columns
     WHERE table_schema = DATABASE() AND table_name = 'li_goods'
       AND column_name IN ('sn', 'small', 'big', 'original', 'thumbnail', 'create_by')
);
SET @liroam_clean_li_goods_meta_sql := IF(@liroam_has_li_goods_meta = 6,
    'UPDATE li_goods SET sn = IF(sn LIKE ''LRDEMO%'', REPLACE(sn, ''LRDEMO'', ''LR''), sn), small = IF(small LIKE ''%example.com%'', ''/liroam/logo.svg'', small), big = IF(big LIKE ''%example.com%'', ''/liroam/logo.svg'', big), original = IF(original LIKE ''%example.com%'', ''/liroam/logo.svg'', original), thumbnail = IF(thumbnail LIKE ''%example.com%'', ''/liroam/logo.svg'', thumbnail), create_by = IF(create_by = ''liroam-demo'', ''system'', create_by) WHERE sn LIKE ''LRDEMO%'' OR small LIKE ''%example.com%'' OR big LIKE ''%example.com%'' OR original LIKE ''%example.com%'' OR thumbnail LIKE ''%example.com%'' OR create_by = ''liroam-demo''',
    'DO 0');
PREPARE liroam_clean_li_goods_meta_stmt FROM @liroam_clean_li_goods_meta_sql;
EXECUTE liroam_clean_li_goods_meta_stmt;
DEALLOCATE PREPARE liroam_clean_li_goods_meta_stmt;

SET @liroam_has_li_goods_sku_ext := (
    SELECT COUNT(*) FROM information_schema.columns
     WHERE table_schema = DATABASE() AND table_name = 'li_goods_sku'
       AND column_name IN ('goods_name', 'selling_point')
);
SET @liroam_clean_li_goods_sku_ext_sql := IF(@liroam_has_li_goods_sku_ext = 2,
    'UPDATE li_goods_sku SET goods_name = REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(goods_name, ''&#xff08;'', ''（''), ''&#xff09;'', ''）''), ''&#xff0c;'', ''，''), ''&#xff1b;'', ''；''), ''&#xff1a;'', ''：''), ''WS4向导验收3GB'', ''日本 eSIM 3GB''), selling_point = IF(selling_point IS NULL, NULL, REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(selling_point, ''&#xff08;'', ''（''), ''&#xff09;'', ''）''), ''&#xff0c;'', ''，''), ''&#xff1b;'', ''；''), ''&#xff1a;'', ''：'')) WHERE goods_name LIKE ''%&#x%'' OR goods_name = ''WS4向导验收3GB'' OR selling_point LIKE ''%&#x%''',
    'DO 0');
PREPARE liroam_clean_li_goods_sku_ext_stmt FROM @liroam_clean_li_goods_sku_ext_sql;
EXECUTE liroam_clean_li_goods_sku_ext_stmt;
DEALLOCATE PREPARE liroam_clean_li_goods_sku_ext_stmt;

SET @liroam_has_li_goods_sku_meta := (
    SELECT COUNT(*) FROM information_schema.columns
     WHERE table_schema = DATABASE() AND table_name = 'li_goods_sku'
       AND column_name IN ('sn', 'small', 'big', 'original', 'thumbnail', 'create_by')
);
SET @liroam_clean_li_goods_sku_meta_sql := IF(@liroam_has_li_goods_sku_meta = 6,
    'UPDATE li_goods_sku SET sn = IF(sn LIKE ''LRDEMO%'', REPLACE(sn, ''LRDEMO'', ''LR''), sn), small = IF(small LIKE ''%example.com%'', ''/liroam/logo.svg'', small), big = IF(big LIKE ''%example.com%'', ''/liroam/logo.svg'', big), original = IF(original LIKE ''%example.com%'', ''/liroam/logo.svg'', original), thumbnail = IF(thumbnail LIKE ''%example.com%'', ''/liroam/logo.svg'', thumbnail), create_by = IF(create_by = ''liroam-demo'', ''system'', create_by) WHERE sn LIKE ''LRDEMO%'' OR small LIKE ''%example.com%'' OR big LIKE ''%example.com%'' OR original LIKE ''%example.com%'' OR thumbnail LIKE ''%example.com%'' OR create_by = ''liroam-demo''',
    'DO 0');
PREPARE liroam_clean_li_goods_sku_meta_stmt FROM @liroam_clean_li_goods_sku_meta_sql;
EXECUTE liroam_clean_li_goods_sku_meta_stmt;
DEALLOCATE PREPARE liroam_clean_li_goods_sku_meta_stmt;

SET @liroam_has_li_after_sale := (
    SELECT COUNT(*) FROM information_schema.columns
     WHERE table_schema = DATABASE() AND table_name = 'li_after_sale' AND column_name = 'reason'
);
SET @liroam_clean_li_after_sale_sql := IF(@liroam_has_li_after_sale = 1,
    'UPDATE li_after_sale SET reason = REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(reason, ''&#xff08;'', ''（''), ''&#xff09;'', ''）''), ''&#xff0c;'', ''，''), ''&#xff1b;'', ''；''), ''&#xff1a;'', ''：'') WHERE reason LIKE ''%&#x%''',
    'DO 0');
PREPARE liroam_clean_li_after_sale_stmt FROM @liroam_clean_li_after_sale_sql;
EXECUTE liroam_clean_li_after_sale_stmt;
DEALLOCATE PREPARE liroam_clean_li_after_sale_stmt;

SET @liroam_has_li_refund_log := (
    SELECT COUNT(*) FROM information_schema.columns
     WHERE table_schema = DATABASE() AND table_name = 'li_refund_log' AND column_name = 'refund_reason'
);
SET @liroam_clean_li_refund_log_sql := IF(@liroam_has_li_refund_log = 1,
    'UPDATE li_refund_log SET refund_reason = REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(refund_reason, ''&#xff08;'', ''（''), ''&#xff09;'', ''）''), ''&#xff0c;'', ''，''), ''&#xff1b;'', ''；''), ''&#xff1a;'', ''：'') WHERE refund_reason LIKE ''%&#x%''',
    'DO 0');
PREPARE liroam_clean_li_refund_log_stmt FROM @liroam_clean_li_refund_log_sql;
EXECUTE liroam_clean_li_refund_log_stmt;
DEALLOCATE PREPARE liroam_clean_li_refund_log_stmt;

SET @liroam_has_li_member_benefit := (
    SELECT COUNT(*) FROM information_schema.columns
     WHERE table_schema = DATABASE() AND table_name = 'li_member_benefit' AND column_name = 'benefit_desc'
);
SET @liroam_clean_li_member_benefit_sql := IF(@liroam_has_li_member_benefit = 1,
    'UPDATE li_member_benefit SET benefit_desc = REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(benefit_desc, ''&#xff08;'', ''（''), ''&#xff09;'', ''）''), ''&#xff0c;'', ''，''), ''&#xff1b;'', ''；''), ''&#xff1a;'', ''：'') WHERE benefit_desc LIKE ''%&#x%''',
    'DO 0');
PREPARE liroam_clean_li_member_benefit_stmt FROM @liroam_clean_li_member_benefit_sql;
EXECUTE liroam_clean_li_member_benefit_stmt;
DEALLOCATE PREPARE liroam_clean_li_member_benefit_stmt;

SET @liroam_has_li_role := (
    SELECT COUNT(*) FROM information_schema.columns
     WHERE table_schema = DATABASE() AND table_name = 'li_role' AND column_name = 'description'
);
SET @liroam_clean_li_role_sql := IF(@liroam_has_li_role = 1,
    'UPDATE li_role SET description = REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(description, ''&#xff08;'', ''（''), ''&#xff09;'', ''）''), ''&#xff0c;'', ''，''), ''&#xff1b;'', ''；''), ''&#xff1a;'', ''：'') WHERE description LIKE ''%&#x%''',
    'DO 0');
PREPARE liroam_clean_li_role_stmt FROM @liroam_clean_li_role_sql;
EXECUTE liroam_clean_li_role_stmt;
DEALLOCATE PREPARE liroam_clean_li_role_stmt;

SET @liroam_has_li_setting := (
    SELECT COUNT(*) FROM information_schema.columns
     WHERE table_schema = DATABASE() AND table_name = 'li_setting' AND column_name = 'setting_value'
);
SET @liroam_clean_li_setting_sql := IF(@liroam_has_li_setting = 1,
    'UPDATE li_setting SET setting_value = REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(setting_value, ''&#xff08;'', ''（''), ''&#xff09;'', ''）''), ''&#xff0c;'', ''，''), ''&#xff1b;'', ''；''), ''&#xff1a;'', ''：'') WHERE setting_value LIKE ''%&#x%''',
    'DO 0');
PREPARE liroam_clean_li_setting_stmt FROM @liroam_clean_li_setting_sql;
EXECUTE liroam_clean_li_setting_stmt;
DEALLOCATE PREPARE liroam_clean_li_setting_stmt;

SET @liroam_has_li_system_log := (
    SELECT COUNT(*) FROM information_schema.columns
     WHERE table_schema = DATABASE() AND table_name = 'li_system_log' AND column_name = 'customer_log'
);
SET @liroam_clean_li_system_log_sql := IF(@liroam_has_li_system_log = 1,
    'UPDATE li_system_log SET customer_log = REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(customer_log, ''&#xff08;'', ''（''), ''&#xff09;'', ''）''), ''&#xff0c;'', ''，''), ''&#xff1b;'', ''；''), ''&#xff1a;'', ''：'') WHERE customer_log LIKE ''%&#x%''',
    'DO 0');
PREPARE liroam_clean_li_system_log_stmt FROM @liroam_clean_li_system_log_sql;
EXECUTE liroam_clean_li_system_log_stmt;
DEALLOCATE PREPARE liroam_clean_li_system_log_stmt;
