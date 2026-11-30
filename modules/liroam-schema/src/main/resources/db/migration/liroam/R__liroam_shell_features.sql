-- 底座功能开关种子（集成方案 §4.1，对照说明见 store 功能地图 feature-map.md；两者不一致以本文件为准并同步功能地图）。
-- 开关：按 feature_key 插入；enabled 只在首次插入时给值，之后以后台「设置 › 功能开关」为准；标题、说明、排序按本文件覆盖；本文件删掉的开关连同绑定删除。
-- 绑定：整表按本文件覆盖。kind：MANAGER_MENU = li_menu.id，STORE_MENU = li_store_menu.id（停放该行及其子孙，分组因此变空时连分组一起停放），
-- BUYER_ROUTE = 老买家端路由名（GET /buyer/liroam/features 返回给前端隐藏），BUYER_API = buyer-api 路径前缀（关闭时后端拒绝，只登记会产生数据或资金的入口）。
-- BUYER_CART_TYPE = 壳 CartTypeEnum 名（/buyer/trade/carts 系列的 cartType / way，含下单体里的 way），BUYER_PROMOTION = 壳 PromotionTypeEnum 名
-- （加购 / 立即购买时按 SKU 此刻生效的促销判，如秒杀走普通 CART / BUY_NOW）；两者关闭时同样返回 91001。
-- 同一入口只归一个开关（uk_shell_feature_binding_ref）。菜单停放由 manager-api 启动时与每次切换开关时按本表同步。

CREATE TEMPORARY TABLE lr_tmp_feature_seed (
    feature_key VARCHAR(64)  NOT NULL PRIMARY KEY,
    title       VARCHAR(64)  NOT NULL,
    enabled     TINYINT(1)   NOT NULL,
    note        VARCHAR(255) NULL,
    sort_order  INT          NOT NULL
) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci;

CREATE TEMPORARY TABLE lr_tmp_feature_binding_seed (
    feature_key VARCHAR(64)  NOT NULL,
    kind        VARCHAR(16)  NOT NULL,
    ref         VARCHAR(255) NOT NULL,
    PRIMARY KEY (kind, ref)
) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci;

INSERT INTO lr_tmp_feature_seed (feature_key, title, enabled, note, sort_order) VALUES
    ('member-group',       '会员分组',       0, '首期无分群运营', 10),
    ('evaluation',         '评价',           0, '首期不开评价', 20),
    ('points',             '积分',           0, '不做积分', 30),
    ('points-mall',        '积分商城',       0, '不做积分兑换', 31),
    ('deposit',            '预存款',         0, '预付资金合规；佣金提现已自研。打开前还要在支付设置里加回余额支付', 40),
    ('member-grade',       '会员等级',       0, '不做会员成长体系', 50),
    ('paid-member',        '付费会员',       0, '无此业务', 51),
    ('shell-aftersale',    '壳售后',         0, '旅行卡退款走退款单；以后卖非卡商品再打开', 60),
    ('goods-audit',        '商品审核',       0, '自营免审', 70),
    ('scheduled-listing',  '定时上架',       0, '首期不用', 71),
    ('shell-stock',        '壳库存',         0, '卡库存是自研卡池', 72),
    ('brand',              '品牌',           0, '供应商不当品牌；做轻游子品牌时再打开', 73),
    ('goods-params',       '商品分组与参数', 0, '使用区域说明由资费数据生成', 74),
    ('virtual-sales',      '虚拟销量',       0, '虚标销量有合规风险，不建议打开', 75),
    ('coupon',             '优惠券',         0, '优惠后实付影响佣金与订单快照，先定口径再打开', 80),
    ('gift-card',          '礼品卡与提货卡', 0, '无此业务', 81),
    ('promotion',          '营销活动',       0, '满减、满折、满赠、多件、单品立减、抽奖、秒杀、拼团、砍价、专题', 82),
    ('live',               '直播',           0, '无此业务', 83),
    ('multi-store',        '多店铺',         0, '只有一个自营店：店铺列表与审核、商家入驻、多商户结算', 90),
    ('pc-decoration',      'PC 装修',        1, '老买家端首页靠装修；新买家站上线后关闭', 100),
    ('mobile-decoration',  '移动装修',       0, '未引入 H5，新买家站不读装修', 101),
    ('feedback',           '意见反馈',       0, '首期由客服渠道承接', 102),
    ('mini-program',       '小程序',         1, '微信小程序购买站与发货管理', 103),
    ('sms-admin',          '短信管理',       0, '真短信接入后打开', 104),
    ('app-version',        'App 版本',       0, '无 App', 105),
    ('shell-distribution', '壳分销商品',     0, '佣金走自研佣金策略、佣金与提现，登记分销商品会算两次佣金，不建议打开', 110),
    ('favorites',          '足迹与收藏',     0, '首期不做', 120),
    ('im',                 '在线客服',       0, 'IM 端不部署，客服走帮助中心', 121),
    ('store-publish',      '商家端发布',     1, '管理端上架向导可用后关闭', 130),
    ('store-goods-extras', '店铺分类与服务', 0, '店铺分类、到店服务、上门服务', 131),
    ('verification',       '订单核销',       0, '不做核销型虚拟订单', 132),
    ('invoice',            '发票',           0, '发票后置', 133),
    ('store-stats',        '商家统计',       0, '统一看管理端统计', 134),
    ('store-pickup',       '自提',           0, '无此业务', 135),
    ('store-decoration',   '店铺装修',       0, '店铺 PC 页面与移动页面', 136),
    ('store-staff',        '店员与服务人员', 0, '自营店后台不对外', 137);

INSERT INTO lr_tmp_feature_binding_seed (feature_key, kind, ref) VALUES
    ('member-group', 'MANAGER_MENU', '2037351341234118657'),

    ('evaluation', 'MANAGER_MENU', '1367042917113266176'),
    ('evaluation', 'STORE_MENU', '1349247081504333824'),
    ('evaluation', 'BUYER_ROUTE', 'CommentList'),
    ('evaluation', 'BUYER_ROUTE', 'AddEval'),
    ('evaluation', 'BUYER_ROUTE', 'EvalDetail'),

    ('points', 'MANAGER_MENU', '1373166892465782784'),
    ('points', 'MANAGER_MENU', '200417160001000002'),
    ('points', 'BUYER_ROUTE', 'Point'),

    ('points-mall', 'MANAGER_MENU', '1407602441964244994'),
    ('points-mall', 'BUYER_ROUTE', 'PointMall'),
    ('points-mall', 'BUYER_ROUTE', 'PointGoodsDetail'),
    ('points-mall', 'BUYER_CART_TYPE', 'POINTS'),

    ('deposit', 'MANAGER_MENU', '1367042490443497472'),
    ('deposit', 'MANAGER_MENU', '200417160001000003'),
    ('deposit', 'BUYER_ROUTE', 'MoneyManagement'),
    ('deposit', 'BUYER_API', '/buyer/trade/recharge'),
    ('deposit', 'BUYER_API', '/buyer/wallet/wallet/withdrawal'),

    ('member-grade', 'MANAGER_MENU', '2053037117402689538'),
    ('member-grade', 'BUYER_ROUTE', 'MemberGrade'),

    ('paid-member', 'MANAGER_MENU', '2121558191760000003'),

    ('shell-aftersale', 'MANAGER_MENU', '1367043980407078912'),
    ('shell-aftersale', 'MANAGER_MENU', '1367044121163726848'),
    ('shell-aftersale', 'MANAGER_MENU', '1367044247978508288'),
    ('shell-aftersale', 'STORE_MENU', '1349254815809298432'),
    ('shell-aftersale', 'STORE_MENU', '1790126919520031'),
    ('shell-aftersale', 'BUYER_ROUTE', 'AfterSale'),
    ('shell-aftersale', 'BUYER_ROUTE', 'ApplyAfterSale'),
    ('shell-aftersale', 'BUYER_ROUTE', 'AfterSaleDetail'),
    ('shell-aftersale', 'BUYER_ROUTE', 'Complain'),
    ('shell-aftersale', 'BUYER_ROUTE', 'ComplainList'),
    ('shell-aftersale', 'BUYER_ROUTE', 'ComplainDetail'),
    ('shell-aftersale', 'BUYER_API', '/buyer/order/afterSale/save'),
    ('shell-aftersale', 'BUYER_API', '/buyer/order/complain'),

    ('goods-audit', 'MANAGER_MENU', '1367045630710513664'),

    ('scheduled-listing', 'MANAGER_MENU', '2121548191760000000'),
    ('scheduled-listing', 'STORE_MENU', '2121548191760000001'),

    ('shell-stock', 'MANAGER_MENU', '102162342145425438'),
    ('shell-stock', 'STORE_MENU', '1349237928434098177'),
    ('shell-stock', 'STORE_MENU', '202512221002'),
    ('shell-stock', 'STORE_MENU', '202611121000'),
    ('shell-stock', 'STORE_MENU', '202512221007'),

    ('brand', 'MANAGER_MENU', '1367045921434501120'),

    ('goods-params', 'MANAGER_MENU', '200401020001000001'),
    ('goods-params', 'MANAGER_MENU', '2002568857217798145'),

    ('virtual-sales', 'MANAGER_MENU', '200401020001000002'),

    ('coupon', 'MANAGER_MENU', '1367049384792948736'),
    ('coupon', 'MANAGER_MENU', '1403988156444962818'),
    ('coupon', 'STORE_MENU', '1367042917113266176'),
    ('coupon', 'BUYER_ROUTE', 'coupon'),
    ('coupon', 'BUYER_ROUTE', 'Coupons'),
    ('coupon', 'BUYER_API', '/buyer/promotion/coupon/receive'),
    ('coupon', 'BUYER_API', '/buyer/promotion/coupon/package/receive'),

    ('gift-card', 'MANAGER_MENU', '2057668382760361986'),
    ('gift-card', 'BUYER_ROUTE', 'MyGiftCards'),
    ('gift-card', 'BUYER_ROUTE', 'PickupCard'),
    ('gift-card', 'BUYER_API', '/buyer/promotion/giftCardCash'),
    ('gift-card', 'BUYER_API', '/buyer/promotion/pickupCard'),

    ('promotion', 'MANAGER_MENU', '1367049500782231552'),
    ('promotion', 'MANAGER_MENU', '2121950000000000001'),
    ('promotion', 'MANAGER_MENU', '2121950000000000002'),
    ('promotion', 'MANAGER_MENU', '2122380000000000001'),
    ('promotion', 'MANAGER_MENU', '2122380000000000002'),
    ('promotion', 'MANAGER_MENU', '102162342145425439'),
    ('promotion', 'MANAGER_MENU', '1367049611578966016'),
    ('promotion', 'MANAGER_MENU', '1367049712657498112'),
    ('promotion', 'MANAGER_MENU', '1430799171593535490'),
    ('promotion', 'MANAGER_MENU', '200417160001000004'),
    ('promotion', 'STORE_MENU', '1367042804944994305'),
    ('promotion', 'STORE_MENU', '2122380000000000011'),
    ('promotion', 'STORE_MENU', '2122380000000000012'),
    ('promotion', 'STORE_MENU', '2121950000000000011'),
    ('promotion', 'STORE_MENU', '2121950000000000012'),
    ('promotion', 'STORE_MENU', '1367040819248234496'),
    ('promotion', 'BUYER_ROUTE', 'seckill'),
    ('promotion', 'BUYER_ROUTE', 'topic'),
    ('promotion', 'BUYER_API', '/buyer/promotion/kanjiaGoods'),
    ('promotion', 'BUYER_API', '/buyer/promotion/lottery'),
    ('promotion', 'BUYER_CART_TYPE', 'PINTUAN'),
    ('promotion', 'BUYER_CART_TYPE', 'KANJIA'),
    ('promotion', 'BUYER_PROMOTION', 'SECKILL'),

    ('live', 'MANAGER_MENU', '2070335987930095617'),
    ('live', 'MANAGER_MENU', '1407601962899230721'),
    ('live', 'STORE_MENU', '1367041575619657728'),

    ('multi-store', 'MANAGER_MENU', '1367048684339986432'),
    ('multi-store', 'MANAGER_MENU', '1367048754229673984'),
    ('multi-store', 'MANAGER_MENU', '1996010100000000001'),
    ('multi-store', 'STORE_MENU', '1357873097859923969'),
    ('multi-store', 'BUYER_ROUTE', 'StoreList'),
    ('multi-store', 'BUYER_ROUTE', 'Merchant'),
    ('multi-store', 'BUYER_ROUTE', 'shopEntry'),
    ('multi-store', 'BUYER_API', '/buyer/store/store/apply'),

    ('pc-decoration', 'MANAGER_MENU', '1367050530030878720'),

    ('mobile-decoration', 'MANAGER_MENU', '1367050673312497664'),
    ('mobile-decoration', 'MANAGER_MENU', '2057668382760361988'),

    ('feedback', 'MANAGER_MENU', '1374154349697040384'),

    ('mini-program', 'MANAGER_MENU', '2121900000000000002'),

    ('sms-admin', 'MANAGER_MENU', '1376450766817984512'),

    ('app-version', 'MANAGER_MENU', '1357584224760102912'),

    ('shell-distribution', 'MANAGER_MENU', '1374177789581721600'),
    ('shell-distribution', 'MANAGER_MENU', '1374177910411231232'),
    ('shell-distribution', 'MANAGER_MENU', '1410862675914764290'),
    ('shell-distribution', 'MANAGER_MENU', '200417160001000005'),
    ('shell-distribution', 'STORE_MENU', '1367043020976816128'),

    ('favorites', 'BUYER_ROUTE', 'MyTracks'),
    ('favorites', 'BUYER_ROUTE', 'Favorites'),

    ('im', 'BUYER_API', '/buyer/common/IM'),

    ('store-publish', 'STORE_MENU', '1349237129847005184'),

    ('store-goods-extras', 'STORE_MENU', '1349246048900243456'),
    ('store-goods-extras', 'STORE_MENU', '1790129155540041'),

    ('verification', 'STORE_MENU', '1790125717803023'),

    ('invoice', 'STORE_MENU', '1367039950368800768'),

    ('store-stats', 'STORE_MENU', '1367044247978508288'),

    ('store-pickup', 'STORE_MENU', '1367048684339986432'),

    ('store-decoration', 'STORE_MENU', '1367048967635861510'),
    ('store-decoration', 'STORE_MENU', '1367048967635861511'),

    ('store-staff', 'STORE_MENU', '1367048967635861505'),
    ('store-staff', 'STORE_MENU', '1790154480050051');

INSERT INTO lr_shell_feature (feature_key, title, enabled, note, sort_order)
SELECT s.feature_key, s.title, s.enabled, s.note, s.sort_order FROM lr_tmp_feature_seed s
ON DUPLICATE KEY UPDATE title = s.title, note = s.note, sort_order = s.sort_order;

DELETE FROM lr_shell_feature WHERE feature_key NOT IN (SELECT feature_key FROM lr_tmp_feature_seed);

DELETE FROM lr_shell_feature_binding;
INSERT INTO lr_shell_feature_binding (feature_key, kind, ref) SELECT feature_key, kind, ref FROM lr_tmp_feature_binding_seed;

DROP TEMPORARY TABLE lr_tmp_feature_binding_seed;
DROP TEMPORARY TABLE lr_tmp_feature_seed;
