-- PC 平台首页（2115743299818201089）换成目的地楼层（只改壳表 li_page_data 数据，不动结构）；值仍等于 V202611261300 换上的出厂值才改，运营改过的不动。
--   活动卡：「限时特价」（秒杀）换「日韩出行」、「领券中心」换「开卡指南」，秒杀与领券默认关闭（功能开关）。
--   用户权益快捷入口：收藏 / 足迹 / 红包 / 客服 换成 我的卡 / 订单 / 佣金 / 帮助。
--   楼层顺序仍是出厂六排时，在「热门套餐」前插入「热门目的地」标题、区域图与目的地导航三排（与买家端兜底页 liroamPreset.js 同值）。
-- 前端另按功能开关隐藏指向已关功能的装修链接，这里只换默认内容。库里没有 li_page_data 时整段跳过。

SET @liroam_has_page := (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() AND table_name = 'li_page_data');
SET @liroam_pc_set_sql := IF(@liroam_has_page > 0,
    'UPDATE li_page_data SET page_data = JSON_SET(page_data, ?, CAST(? AS JSON))
      WHERE id = ? AND JSON_VALID(page_data) AND JSON_UNQUOTE(JSON_EXTRACT(page_data, ?)) = ? AND JSON_EXTRACT(page_data, ?) = CAST(? AS JSON)',
    'DO ?, ?, ?, ?, ?, ?, ?');
PREPARE liroam_pc_set FROM @liroam_pc_set_sql;

SET @page := 2115743299818201089;

SET @cmp := '$.list[3].components[0]', @cid := 'cmp_1793267546877_v2psi';
SET @p := CONCAT(@cmp, '.options.cards'), @cp := CONCAT(@cmp, '.id');
SET @old := '[{"title": "限时特价", "subtitle": "热门套餐限时优惠", "bgImg": "/liroam/decorate/promo-1.svg", "url": "/seckill"},
  {"title": "新上架", "subtitle": "新开通目的地套餐", "bgImg": "/liroam/decorate/promo-2.svg", "url": "/goodsList"},
  {"title": "续费加包", "subtitle": "原卡在线办理，无需换卡", "bgImg": "/liroam/decorate/promo-3.svg", "url": "/home/MyTravelCards"},
  {"title": "领券中心", "subtitle": "下单前先领券", "bgImg": "/liroam/decorate/promo-4.svg", "url": "/coupon"}]';
SET @new := '[{"title": "日韩出行", "subtitle": "日本、韩国热门套餐", "bgImg": "/liroam/decorate/promo-1.svg", "url": "/goodsList?keyword=%E6%97%A5%E6%9C%AC"},
  {"title": "新上架", "subtitle": "新开通目的地套餐", "bgImg": "/liroam/decorate/promo-2.svg", "url": "/goodsList"},
  {"title": "续费加包", "subtitle": "原卡在线办理，无需换卡", "bgImg": "/liroam/decorate/promo-3.svg", "url": "/home/MyTravelCards"},
  {"title": "开卡指南", "subtitle": "eSIM 安装与设备兼容", "bgImg": "/liroam/decorate/promo-4.svg", "url": "/article"}]';
EXECUTE liroam_pc_set USING @p, @new, @page, @cp, @cid, @p, @old;

SET @cmp := '$.list[2].components[2]', @cid := 'cmp_1793267529376_s645r';
SET @p := CONCAT(@cmp, '.options.services'), @cp := CONCAT(@cmp, '.id');
SET @old := '[{"name": "收藏", "url": "/member/favorites", "icon": "Star"}, {"name": "足迹", "url": "/member/footprint", "icon": "Clock"},
  {"name": "红包", "url": "/couponCenter", "icon": "Present"}, {"name": "客服", "url": "/article", "icon": "Service"}]';
SET @new := '[{"name": "我的卡", "url": "/home/MyTravelCards", "icon": "CreditCard"}, {"name": "订单", "url": "/home/MyOrder", "icon": "List"},
  {"name": "佣金", "url": "/home/MyCommission", "icon": "Wallet"}, {"name": "帮助", "url": "/article", "icon": "Service"}]';
EXECUTE liroam_pc_set USING @p, @new, @page, @cp, @cid, @p, @old;

DEALLOCATE PREPARE liroam_pc_set;

SET @liroam_pc_rows_sql := IF(@liroam_has_page > 0,
    'UPDATE li_page_data SET page_data = JSON_ARRAY_INSERT(page_data, ''$.list[4]'', CAST(? AS JSON), ''$.list[5]'', CAST(? AS JSON), ''$.list[6]'', CAST(? AS JSON))
      WHERE id = ? AND JSON_VALID(page_data) AND JSON_EXTRACT(page_data, ''$.list[*].id'') = CAST(? AS JSON)',
    'DO ?, ?, ?, ?, ?');
PREPARE liroam_pc_rows FROM @liroam_pc_rows_sql;
SET @rows := '["row_1793267493325_ezo48", "row_1793267497509_t3n4h", "row_1793267517026_plue6", "row_1793267546877_j629a",
  "row_1793268768622_krg93", "row_1793267810637_03mmz"]';
SET @title := '{"id":"row_liroam_dest_title","rowStyle":{"gap":0,"width":"1400","height":"60","margin":[0,0,0,0],"radius":[0,0,0,0],"padding":[0,0,0,0]},
  "components":[{"id":"cmp_liroam_dest_title","icon":"Edit","name":"标题栏","type":"titleBar",
  "options":{"align":"left","moreUrl":"/goodsList","moreText":"全部目的地 >","showMore":true,"subtitle":"按目的地选购旅行通信卡","mainTitle":"热门目的地"},
  "componentStyle":{"margin":[10,0,5,0],"radius":[0,0,0,0],"padding":[16,8,12,8],"widthRatio":"100%","backgroundColor":"transparent","backgroundImage":""}}]}';
SET @regions := '{"id":"row_liroam_dest_regions","rowStyle":{"gap":0,"width":"1400","height":"","margin":[0,0,0,0],"radius":[0,0,0,0],"padding":[0,0,0,0]},
  "components":[{"id":"cmp_liroam_dest_regions","icon":"Medal","name":"品牌图","type":"brandWall","options":{"gap":12,"columns":4,"items":[
  {"title":"日韩专区 · 热门套餐","img":"/liroam/decorate/brand-1.svg","url":"/goodsList?keyword=%E6%97%A5%E6%9C%AC"},
  {"title":"东南亚 · 多国通用","img":"/liroam/decorate/brand-2.svg","url":"/goodsList?keyword=%E6%B3%B0%E5%9B%BD"},
  {"title":"欧洲多国 · 一卡畅游","img":"/liroam/decorate/brand-3.svg","url":"/goodsList?keyword=%E6%AC%A7%E6%B4%B2"},
  {"title":"港澳台 · 短途必备","img":"/liroam/decorate/brand-4.svg","url":"/goodsList?keyword=%E9%A6%99%E6%B8%AF"}]},
  "componentStyle":{"margin":[0,0,0,0],"radius":[0,0,0,0],"padding":[10,0,10,0],"widthRatio":"100%","backgroundColor":"transparent","backgroundImage":""}}]}';
SET @nav := '{"id":"row_liroam_dest_nav","rowStyle":{"gap":0,"width":"1400","height":"48","margin":[0,0,0,0],"radius":[0,0,0,0],"padding":[0,0,0,0]},
  "components":[{"id":"cmp_liroam_dest_nav","icon":"List","name":"类目导航","type":"categoryNav","options":{"navItems":[
  {"title":"日本","img":"/liroam/decorate/nav-1.svg","url":"/goodsList?keyword=%E6%97%A5%E6%9C%AC","badge":""},
  {"title":"韩国","img":"/liroam/decorate/nav-2.svg","url":"/goodsList?keyword=%E9%9F%A9%E5%9B%BD","badge":""},
  {"title":"泰国","img":"/liroam/decorate/nav-3.svg","url":"/goodsList?keyword=%E6%B3%B0%E5%9B%BD","badge":""},
  {"title":"新加坡","img":"/liroam/decorate/nav-4.svg","url":"/goodsList?keyword=%E6%96%B0%E5%8A%A0%E5%9D%A1","badge":""},
  {"title":"中国香港","img":"/liroam/decorate/nav-5.svg","url":"/goodsList?keyword=%E4%B8%AD%E5%9B%BD%E9%A6%99%E6%B8%AF","badge":""},
  {"title":"欧洲多国","img":"/liroam/decorate/nav-6.svg","url":"/goodsList?keyword=%E6%AC%A7%E6%B4%B2%E5%A4%9A%E5%9B%BD","badge":""},
  {"title":"美国","img":"/liroam/decorate/nav-7.svg","url":"/goodsList?keyword=%E7%BE%8E%E5%9B%BD","badge":""},
  {"title":"澳新","img":"/liroam/decorate/nav-8.svg","url":"/goodsList?keyword=%E6%BE%B3%E6%96%B0","badge":""},
  {"title":"中东","img":"/liroam/decorate/nav-9.svg","url":"/goodsList?keyword=%E4%B8%AD%E4%B8%9C","badge":""},
  {"title":"全球通用","img":"/liroam/decorate/nav-10.svg","url":"/goodsList?keyword=%E5%85%A8%E7%90%83%E9%80%9A%E7%94%A8","badge":""}],
  "textColor":"#334155","activeColor":"#0B7A75","showAllCategory":false,"allCategoryText":"全部分类","allCategoryIcon":""},
  "componentStyle":{"height":42,"margin":[0,0,0,0],"radius":[8,8,8,8],"padding":[0,0,0,0],"widthRatio":"100%","backgroundColor":"#ffffff","backgroundImage":""}}]}';
EXECUTE liroam_pc_rows USING @title, @regions, @nav, @page, @rows;
DEALLOCATE PREPARE liroam_pc_rows;
