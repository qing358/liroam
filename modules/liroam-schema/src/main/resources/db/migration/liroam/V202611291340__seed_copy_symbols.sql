-- 演示 / 品牌种子可见串符号收敛（ui-polish-proposal §4.3）：禁 ✨；「」克制；· 两项内可留；— 仅空值。
-- 已落地库与新装均走本迁移；不改正文业务规则。库里没有对应壳表时跳过。

-- 关于我们等文章：去掉装饰性直角引号
SET @liroam_has_article := (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() AND table_name = 'li_article');
SET @liroam_sym_article_sql := IF(@liroam_has_article > 0,
    'UPDATE li_article SET content = REPLACE(REPLACE(content, ?, ?), ?, ?) WHERE INSTR(content, ?) > 0 OR INSTR(content, ?) > 0',
    'DO ?, ?, ?, ?, ?, ?');
PREPARE liroam_sym_article FROM @liroam_sym_article_sql;
SET @q1 := '「我的卡」', @r1 := '我的卡', @q2 := '「我的订单」', @r2 := '我的订单';
EXECUTE liroam_sym_article USING @q1, @r1, @q2, @r2, @q1, @q2;
SET @q1 := '「添加 eSIM」', @r1 := '添加 eSIM', @q2 := '「使用区域说明」', @r2 := '使用区域说明';
EXECUTE liroam_sym_article USING @q1, @r1, @q2, @r2, @q1, @q2;
DEALLOCATE PREPARE liroam_sym_article;

-- 装修页公告等：去掉「我的卡」外包引号
SET @liroam_has_page := (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() AND table_name = 'li_page_data');
SET @liroam_sym_page_sql := IF(@liroam_has_page > 0,
    'UPDATE li_page_data SET page_data = REPLACE(page_data, ?, ?) WHERE INSTR(page_data, ?) > 0',
    'DO ?, ?, ?');
PREPARE liroam_sym_page FROM @liroam_sym_page_sql;
SET @old := '「我的卡」', @new := '我的卡';
EXECUTE liroam_sym_page USING @old, @new, @old;
DEALLOCATE PREPARE liroam_sym_page;

-- 分销精选分享文案：去掉 ✨（上游出厂模板）
SET @liroam_has_setting := (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() AND table_name = 'li_setting');
SET @liroam_sym_setting_sql := IF(@liroam_has_setting > 0,
    'UPDATE li_setting SET setting_value = REPLACE(setting_value, ?, ?) WHERE id = ? AND INSTR(setting_value, ?) > 0',
    'DO ?, ?, ?, ?');
PREPARE liroam_sym_setting FROM @liroam_sym_setting_sql;
SET @spark := '✨', @empty := '', @sid := 'DISTRIBUTION_FEATURED_GOODS_SETTING';
EXECUTE liroam_sym_setting USING @spark, @empty, @sid, @spark;
DEALLOCATE PREPARE liroam_sym_setting;

-- 演示壳商品介绍：去掉「使用区域说明」外包引号（号段与 deploy/dev-demo.sql 一致）
SET @liroam_has_goods := (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() AND table_name = 'li_goods');
SET @liroam_sym_goods_sql := IF(@liroam_has_goods > 0,
    'UPDATE li_goods SET intro = REPLACE(intro, ?, ?) WHERE id BETWEEN ? AND ? AND INSTR(intro, ?) > 0',
    'DO ?, ?, ?, ?, ?');
PREPARE liroam_sym_goods FROM @liroam_sym_goods_sql;
SET @old := '「使用区域说明」', @new := '使用区域说明', @lo := 9100000000000000001, @hi := 9100000000000000099;
EXECUTE liroam_sym_goods USING @old, @new, @lo, @hi, @old;
DEALLOCATE PREPARE liroam_sym_goods;
