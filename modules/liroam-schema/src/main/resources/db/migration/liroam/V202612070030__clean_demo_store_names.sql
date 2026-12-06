-- 清理壳表遗留的「演示自营店 / 本机演示店铺 / 演示店主」占位词：
-- 仅在对应壳表与列存在时执行幂等替换，保持与最小测试库兼容。

SET @liroam_has_store_name := (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'li_store' AND column_name = 'store_name');
SET @liroam_store_name_sql := IF(@liroam_has_store_name > 0,
    'UPDATE li_store SET store_name = ''轻游官方自营店'' WHERE store_name = ''演示自营店''',
    'DO 0');
PREPARE liroam_store_name_stmt FROM @liroam_store_name_sql;
EXECUTE liroam_store_name_stmt;
DEALLOCATE PREPARE liroam_store_name_stmt;

SET @liroam_has_store_desc := (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'li_store' AND column_name = 'store_desc');
SET @liroam_store_desc_sql := IF(@liroam_has_store_desc > 0,
    'UPDATE li_store SET store_desc = ''轻游 Liroam 官方自营店铺'' WHERE store_desc = ''本机演示店铺''',
    'DO 0');
PREPARE liroam_store_desc_stmt FROM @liroam_store_desc_sql;
EXECUTE liroam_store_desc_stmt;
DEALLOCATE PREPARE liroam_store_desc_stmt;

SET @liroam_has_store_detail_name := (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'li_store_detail' AND column_name = 'store_name');
SET @liroam_store_detail_sql := IF(@liroam_has_store_detail_name > 0,
    'UPDATE li_store_detail SET store_name = ''轻游官方自营店'' WHERE store_name = ''演示自营店''',
    'DO 0');
PREPARE liroam_store_detail_stmt FROM @liroam_store_detail_sql;
EXECUTE liroam_store_detail_stmt;
DEALLOCATE PREPARE liroam_store_detail_stmt;

SET @liroam_has_goods_store_name := (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'li_goods' AND column_name = 'store_name');
SET @liroam_goods_store_sql := IF(@liroam_has_goods_store_name > 0,
    'UPDATE li_goods SET store_name = ''轻游官方自营店'' WHERE store_name = ''演示自营店''',
    'DO 0');
PREPARE liroam_goods_store_stmt FROM @liroam_goods_store_sql;
EXECUTE liroam_goods_store_stmt;
DEALLOCATE PREPARE liroam_goods_store_stmt;

SET @liroam_has_sku_store_name := (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'li_goods_sku' AND column_name = 'store_name');
SET @liroam_sku_store_sql := IF(@liroam_has_sku_store_name > 0,
    'UPDATE li_goods_sku SET store_name = ''轻游官方自营店'' WHERE store_name = ''演示自营店''',
    'DO 0');
PREPARE liroam_sku_store_stmt FROM @liroam_sku_store_sql;
EXECUTE liroam_sku_store_stmt;
DEALLOCATE PREPARE liroam_sku_store_stmt;

SET @liroam_has_order_store_name := (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'li_order' AND column_name = 'store_name');
SET @liroam_order_store_sql := IF(@liroam_has_order_store_name > 0,
    'UPDATE li_order SET store_name = ''轻游官方自营店'' WHERE store_name = ''演示自营店''',
    'DO 0');
PREPARE liroam_order_store_stmt FROM @liroam_order_store_sql;
EXECUTE liroam_order_store_stmt;
DEALLOCATE PREPARE liroam_order_store_stmt;

SET @liroam_has_member_nick := (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'li_member' AND column_name = 'nick_name');
SET @liroam_member_nick_sql := IF(@liroam_has_member_nick > 0,
    'UPDATE li_member SET nick_name = ''轻游自营店长'' WHERE nick_name = ''演示店主''',
    'DO 0');
PREPARE liroam_member_nick_stmt FROM @liroam_member_nick_sql;
EXECUTE liroam_member_nick_stmt;
DEALLOCATE PREPARE liroam_member_nick_stmt;
