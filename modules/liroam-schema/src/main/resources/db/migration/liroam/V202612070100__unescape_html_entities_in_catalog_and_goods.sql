-- 清洗历史入库时被 XssHttpServletRequestWrapper (OWASP HtmlPolicyBuilder) 转义为 &#43; / &#39; / &#61; / &#64; / &amp; 的套餐名、商品名与规格名：
-- 1. 自研目录表直接幂等替换；
-- 2. 商城壳表（li_goods / li_goods_sku / li_order_item）按 information_schema 判定列存在后执行，兼容最小测试库。

UPDATE lr_plan_template
   SET name = REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(name, '&#43;', '+'), '&#39;', ''''), '&#61;', '='), '&#64;', '@'), '&amp;', '&')
 WHERE name LIKE '%&#%' OR name LIKE '%&amp;%';

UPDATE lr_card_product
   SET name = REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(name, '&#43;', '+'), '&#39;', ''''), '&#61;', '='), '&#64;', '@'), '&amp;', '&')
 WHERE name LIKE '%&#%' OR name LIKE '%&amp;%';

UPDATE lr_usage_region
   SET name_zh = REPLACE(REPLACE(name_zh, '&#43;', '+'), '&amp;', '&')
 WHERE name_zh LIKE '%&#%' OR name_zh LIKE '%&amp;%';

UPDATE lr_region_group
   SET name_zh = REPLACE(REPLACE(name_zh, '&#43;', '+'), '&amp;', '&'),
       name_en = IF(name_en IS NULL, NULL, REPLACE(REPLACE(name_en, '&#43;', '+'), '&amp;', '&')),
       aliases = IF(aliases IS NULL, NULL, REPLACE(REPLACE(aliases, '&#43;', '+'), '&amp;', '&'))
 WHERE name_zh LIKE '%&#%' OR name_zh LIKE '%&amp;%'
    OR name_en LIKE '%&#%' OR name_en LIKE '%&amp;%'
    OR aliases LIKE '%&#%' OR aliases LIKE '%&amp;%';

UPDATE lr_card_product_region
   SET restriction_note = REPLACE(REPLACE(restriction_note, '&#43;', '+'), '&amp;', '&')
 WHERE restriction_note LIKE '%&#%' OR restriction_note LIKE '%&amp;%';

SET @liroam_has_li_goods := (
    SELECT COUNT(*) FROM information_schema.columns
     WHERE table_schema = DATABASE() AND table_name = 'li_goods'
       AND column_name IN ('goods_name', 'selling_point', 'intro', 'mobile_intro')
);
SET @liroam_unescape_li_goods_sql := IF(@liroam_has_li_goods = 4,
    'UPDATE li_goods SET goods_name = REPLACE(REPLACE(REPLACE(goods_name, ''&#43;'', ''+''), ''&#39;'', ''''''''), ''&amp;'', ''&''), selling_point = IF(selling_point IS NULL, NULL, REPLACE(REPLACE(REPLACE(selling_point, ''&#43;'', ''+''), ''&#39;'', ''''''''), ''&amp;'', ''&'')), intro = IF(intro IS NULL, NULL, REPLACE(REPLACE(intro, ''&#43;'', ''+''), ''&amp;'', ''&'')), mobile_intro = IF(mobile_intro IS NULL, NULL, REPLACE(REPLACE(mobile_intro, ''&#43;'', ''+''), ''&amp;'', ''&'')) WHERE goods_name LIKE ''%&#%'' OR goods_name LIKE ''%&amp;%'' OR selling_point LIKE ''%&#%'' OR selling_point LIKE ''%&amp;%'' OR intro LIKE ''%&#43;%'' OR mobile_intro LIKE ''%&#43;%''',
    'DO 0');
PREPARE liroam_unescape_li_goods_stmt FROM @liroam_unescape_li_goods_sql;
EXECUTE liroam_unescape_li_goods_stmt;
DEALLOCATE PREPARE liroam_unescape_li_goods_stmt;

SET @liroam_has_li_goods_sku := (
    SELECT COUNT(*) FROM information_schema.columns
     WHERE table_schema = DATABASE() AND table_name = 'li_goods_sku'
       AND column_name IN ('goods_name', 'simple_specs', 'specs', 'selling_point', 'intro', 'mobile_intro')
);
SET @liroam_unescape_li_goods_sku_sql := IF(@liroam_has_li_goods_sku = 6,
    'UPDATE li_goods_sku SET goods_name = REPLACE(REPLACE(REPLACE(goods_name, ''&#43;'', ''+''), ''&#39;'', ''''''''), ''&amp;'', ''&''), simple_specs = IF(simple_specs IS NULL, NULL, REPLACE(REPLACE(REPLACE(simple_specs, ''&#43;'', ''+''), ''&#39;'', ''''''''), ''&amp;'', ''&'')), specs = IF(specs IS NULL, NULL, REPLACE(REPLACE(REPLACE(specs, ''&#43;'', ''+''), ''&#39;'', ''''''''), ''&amp;'', ''&'')), selling_point = IF(selling_point IS NULL, NULL, REPLACE(REPLACE(REPLACE(selling_point, ''&#43;'', ''+''), ''&#39;'', ''''''''), ''&amp;'', ''&'')), intro = IF(intro IS NULL, NULL, REPLACE(REPLACE(intro, ''&#43;'', ''+''), ''&amp;'', ''&'')), mobile_intro = IF(mobile_intro IS NULL, NULL, REPLACE(REPLACE(mobile_intro, ''&#43;'', ''+''), ''&amp;'', ''&'')) WHERE goods_name LIKE ''%&#%'' OR goods_name LIKE ''%&amp;%'' OR simple_specs LIKE ''%&#%'' OR simple_specs LIKE ''%&amp;%'' OR specs LIKE ''%&#%'' OR specs LIKE ''%&amp;%'' OR selling_point LIKE ''%&#%'' OR intro LIKE ''%&#43;%'' OR mobile_intro LIKE ''%&#43;%''',
    'DO 0');
PREPARE liroam_unescape_li_goods_sku_stmt FROM @liroam_unescape_li_goods_sku_sql;
EXECUTE liroam_unescape_li_goods_sku_stmt;
DEALLOCATE PREPARE liroam_unescape_li_goods_sku_stmt;

SET @liroam_has_li_order_item := (
    SELECT COUNT(*) FROM information_schema.columns
     WHERE table_schema = DATABASE() AND table_name = 'li_order_item'
       AND column_name IN ('goods_name', 'specs')
);
SET @liroam_unescape_li_order_item_sql := IF(@liroam_has_li_order_item = 2,
    'UPDATE li_order_item SET goods_name = REPLACE(REPLACE(goods_name, ''&#43;'', ''+''), ''&amp;'', ''&''), specs = IF(specs IS NULL, NULL, REPLACE(REPLACE(specs, ''&#43;'', ''+''), ''&amp;'', ''&'')) WHERE goods_name LIKE ''%&#%'' OR goods_name LIKE ''%&amp;%'' OR specs LIKE ''%&#%'' OR specs LIKE ''%&amp;%''',
    'DO 0');
PREPARE liroam_unescape_li_order_item_stmt FROM @liroam_unescape_li_order_item_sql;
EXECUTE liroam_unescape_li_order_item_stmt;
DEALLOCATE PREPARE liroam_unescape_li_order_item_stmt;
