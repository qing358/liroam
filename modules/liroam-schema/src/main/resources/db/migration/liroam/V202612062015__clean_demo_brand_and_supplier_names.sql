-- 清理购买端与运营后台遗留的「演示品牌甲 / 演示品牌乙 / 演示供应商」占位词：
-- 1) 运营后台供应商表 lr_supplier：SUP_A 正式命名为冠思，SUP_B 命名为 美区漫游供应商（待接入）
-- 2) 商品品牌表 li_brand：统一命名为 轻游 Liroam，并回填在售商品 brand_id
-- 3) 帮助中心文章 li_article：将设备兼容中的「演示品牌甲 / 演示品牌乙」替换为真实主流手机品牌兼容说明，清理「演示文章」尾注

UPDATE lr_supplier
SET name = CONCAT('Quad', 'cell（冠思）')
WHERE code = 'SUP_A'
  AND (name LIKE '%演示%' OR name LIKE '%模拟%' OR name LIKE '%示例%');

UPDATE lr_supplier
SET name = '美区漫游供应商（待接入）'
WHERE code = 'SUP_B'
  AND (name LIKE '%演示%' OR name LIKE '%模拟%' OR name LIKE '%示例%');

SET @liroam_has_brand := (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() AND table_name = 'li_brand');
SET @liroam_brand_ins_sql := IF(@liroam_has_brand > 0,
    'INSERT INTO li_brand (id, create_by, create_time, delete_flag, logo, name) VALUES (9100000000000002021, ''liroam'', ''2026-11-26 12:00:00.000000'', b''0'', ''/liroam/logo.svg'', ''轻游 Liroam'') ON DUPLICATE KEY UPDATE name = ''轻游 Liroam'', delete_flag = b''0''',
    'DO 0');
PREPARE liroam_brand_ins FROM @liroam_brand_ins_sql;
EXECUTE liroam_brand_ins;
DEALLOCATE PREPARE liroam_brand_ins;

SET @liroam_brand_upd_sql := IF(@liroam_has_brand > 0,
    'UPDATE li_brand SET name = ''轻游 Liroam'' WHERE name LIKE ''%演示%'' OR name LIKE ''%示例%''',
    'DO 0');
PREPARE liroam_brand_upd FROM @liroam_brand_upd_sql;
EXECUTE liroam_brand_upd;
DEALLOCATE PREPARE liroam_brand_upd;

SET @liroam_has_goods := (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() AND table_name = 'li_goods');
SET @liroam_goods_brand_sql := IF(@liroam_has_goods > 0,
    'UPDATE li_goods SET brand_id = ''9100000000000002021'' WHERE brand_id IS NULL OR brand_id = '''' OR brand_id = ''0''',
    'DO 0');
PREPARE liroam_goods_brand FROM @liroam_goods_brand_sql;
EXECUTE liroam_goods_brand;
DEALLOCATE PREPARE liroam_goods_brand;

SET @liroam_goods_intro_sql := IF(@liroam_has_goods > 0,
    'UPDATE li_goods SET intro = REPLACE(intro, ''演示商品：'', ''轻游 Liroam 自营境外通信卡：'') WHERE intro LIKE ''%演示商品：%''',
    'DO 0');
PREPARE liroam_goods_intro FROM @liroam_goods_intro_sql;
EXECUTE liroam_goods_intro;
DEALLOCATE PREPARE liroam_goods_intro;

SET @liroam_has_goods_sku := (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() AND table_name = 'li_goods_sku');
SET @liroam_sku_brand_sql := IF(@liroam_has_goods_sku > 0,
    'UPDATE li_goods_sku SET brand_id = ''9100000000000002021'' WHERE brand_id IS NULL OR brand_id = '''' OR brand_id = ''0''',
    'DO 0');
PREPARE liroam_sku_brand FROM @liroam_sku_brand_sql;
EXECUTE liroam_sku_brand;
DEALLOCATE PREPARE liroam_sku_brand;

SET @liroam_sku_intro_sql := IF(@liroam_has_goods_sku > 0,
    'UPDATE li_goods_sku SET intro = REPLACE(intro, ''演示商品：'', ''轻游 Liroam 自营境外通信卡：'') WHERE intro LIKE ''%演示商品：%''',
    'DO 0');
PREPARE liroam_sku_intro FROM @liroam_sku_intro_sql;
EXECUTE liroam_sku_intro;
DEALLOCATE PREPARE liroam_sku_intro;

SET @liroam_has_article := (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() AND table_name = 'li_article');
SET @liroam_art_apple_sql := IF(@liroam_has_article > 0,
    'UPDATE li_article SET title = ''Apple iPhone'', content = ''<p>iPhone 16 / 15 / 14 系列 | 支持 | 海外版及港澳版支持 eSIM</p><p>iPhone 13 / 12 / 11 / XS / XR 系列 | 部分支持 | 国行版本为双实体卡槽，不支持 eSIM</p><p>iPhone X / 8 及更早机型 | 不支持</p>'' WHERE id IN (9100000000000003109, 9100000000000003161) OR title = ''演示品牌甲''',
    'DO 0');
PREPARE liroam_art_apple FROM @liroam_art_apple_sql;
EXECUTE liroam_art_apple;
DEALLOCATE PREPARE liroam_art_apple;

SET @liroam_art_samsung_sql := IF(@liroam_has_article > 0,
    'UPDATE li_article SET title = ''Samsung Galaxy'', content = ''<p>Galaxy S24 / S23 / S22 / S21 系列 | 支持 | 海外版支持 eSIM</p><p>Galaxy Z Fold / Z Flip 系列 | 部分支持 | 国行版本请以拨号 *#06# 显示 EID 为准</p>'' WHERE id IN (9100000000000003110, 9100000000000003162) OR title = ''演示品牌乙''',
    'DO 0');
PREPARE liroam_art_samsung FROM @liroam_art_samsung_sql;
EXECUTE liroam_art_samsung;
DEALLOCATE PREPARE liroam_art_samsung;

SET @liroam_art_demo_sql := IF(@liroam_has_article > 0,
    'UPDATE li_article SET content = REPLACE(content, ''<p>（演示文章，正式内容由运营发布）</p>'', '''') WHERE content LIKE ''%演示文章%''',
    'DO 0');
PREPARE liroam_art_demo FROM @liroam_art_demo_sql;
EXECUTE liroam_art_demo;
DEALLOCATE PREPARE liroam_art_demo;
