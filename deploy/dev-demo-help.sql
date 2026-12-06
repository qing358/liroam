-- 本机帮助中心文章：由 `node scripts/dev.mjs demo` 执行，幂等。
-- 分类由迁移 *__help_article_categories.sql 建好（帮助中心 9100000000000003000 及其子分类）；运营可在后台「文章管理」修改。
-- 设备兼容：一篇文章 = 一个品牌，每行「机型 | 支持情况 | 说明」（支持 / 部分支持 / 不支持）。

SET NAMES utf8mb4 COLLATE utf8mb4_general_ci;

SET @lr_demo_ts := '2026-11-26 12:00:00';
INSERT IGNORE INTO li_article (id, create_by, create_time, delete_flag, category_id, content, sort, title, type, open_status) VALUES
    (9100000000000003101, 'liroam', @lr_demo_ts, b'0', '9100000000000003009',
     '<p>eSIM 是写进手机里的电子卡，付款后在线发码，扫码即可安装；实体卡需要寄送，插卡使用。</p>', 1, 'eSIM 和实体卡有什么区别？', 'OTHER', b'1'),
    (9100000000000003102, 'liroam', @lr_demo_ts, b'0', '9100000000000003009',
     '<p>付款成功后可在我的卡查看安装二维码，同时会发送到您绑定的电子邮箱。</p>', 2, '付款后在哪里查看 eSIM？', 'OTHER', b'1'),
    (9100000000000003103, 'liroam', @lr_demo_ts, b'0', '9100000000000003009',
     '<p>在我的卡查看实时剩余用量，可直接选择同卡续费或加包，无需重新换卡。</p>', 3, '流量用完了怎么办？', 'OTHER', b'1'),
    (9100000000000003111, 'liroam', @lr_demo_ts, b'0', '9100000000000003002',
     '<h2>安装步骤</h2><ol><li>连接稳定 Wi-Fi</li><li>打开手机设置里的蜂窝网络 / SIM 卡管理，选择添加 eSIM</li><li>扫描我的卡或邮箱里的二维码完成安装，到达目的地后开启数据漫游即可上网</li></ol>', 1, '如何安装 eSIM？', 'OTHER', b'1'),
    (9100000000000003121, 'liroam', @lr_demo_ts, b'0', '9100000000000003003',
     '<p>登录后在我的卡选择这张卡，即可查看剩余流量与有效期。</p>', 1, '怎么查看剩余流量？', 'OTHER', b'1'),
    (9100000000000003131, 'liroam', @lr_demo_ts, b'0', '9100000000000003004',
     '<p>未激活使用的套餐可在我的订单找到对应订单申请售后退款，具体规则以购买须知为准。</p>', 1, '如何申请退款？', 'OTHER', b'1'),
    (9100000000000003141, 'liroam', @lr_demo_ts, b'0', '9100000000000003005',
     '<p>在其他平台购买的轻游通信卡，可在我的卡用订单号与下单手机号认领后查看二维码与用量。</p>', 1, '在其他平台买的卡怎么查看？', 'OTHER', b'1'),
    (9100000000000003151, 'liroam', @lr_demo_ts, b'0', '9100000000000003006',
     '<p>请确认已在手机设置中启用这张卡的移动数据与数据漫游，并将蜂窝数据切换至该 eSIM 线路。</p>', 1, '到达后无法上网怎么办？', 'OTHER', b'1'),
    (9100000000000003161, 'liroam', @lr_demo_ts, b'0', '9100000000000003001',
     '<p>iPhone 16 / 15 / 14 系列 | 支持 | 海外版及港澳版支持 eSIM</p><p>iPhone 13 / 12 / 11 / XS / XR 系列 | 部分支持 | 国行版本为双实体卡槽，不支持 eSIM</p><p>iPhone X / 8 及更早机型 | 不支持</p>', 1, 'Apple iPhone', 'OTHER', b'1'),
    (9100000000000003162, 'liroam', @lr_demo_ts, b'0', '9100000000000003001',
     '<p>Galaxy S24 / S23 / S22 / S21 系列 | 支持 | 海外版支持 eSIM</p><p>Galaxy Z Fold / Z Flip 系列 | 部分支持 | 国行版本请以拨号 *#06# 显示 EID 为准</p>', 2, 'Samsung Galaxy', 'OTHER', b'1');
-- INSERT IGNORE 不覆盖已有正文：按本文件口径幂等更新
UPDATE li_article SET content = '<p>eSIM 是写进手机里的电子卡，付款后在线发码，扫码即可安装；实体卡需要寄送，插卡使用。</p>' WHERE id = 9100000000000003101;
UPDATE li_article SET content = '<p>付款成功后可在我的卡查看安装二维码，同时会发送到您绑定的电子邮箱。</p>' WHERE id = 9100000000000003102;
UPDATE li_article SET content = '<p>在我的卡查看实时剩余用量，可直接选择同卡续费或加包，无需重新换卡。</p>' WHERE id = 9100000000000003103;
UPDATE li_article SET content = '<h2>安装步骤</h2><ol><li>连接稳定 Wi-Fi</li><li>打开手机设置里的蜂窝网络 / SIM 卡管理，选择添加 eSIM</li><li>扫描我的卡或邮箱里的二维码完成安装，到达目的地后开启数据漫游即可上网</li></ol>' WHERE id = 9100000000000003111;
UPDATE li_article SET content = '<p>登录后在我的卡选择这张卡，即可查看剩余流量与有效期。</p>' WHERE id = 9100000000000003121;
UPDATE li_article SET content = '<p>未激活使用的套餐可在我的订单找到对应订单申请售后退款，具体规则以购买须知为准。</p>' WHERE id = 9100000000000003131;
UPDATE li_article SET content = '<p>在其他平台购买的轻游通信卡，可在我的卡用订单号与下单手机号认领后查看二维码与用量。</p>' WHERE id = 9100000000000003141;
UPDATE li_article SET content = '<p>请确认已在手机设置中启用这张卡的移动数据与数据漫游，并将蜂窝数据切换至该 eSIM 线路。</p>' WHERE id = 9100000000000003151;
UPDATE li_article SET title = 'Apple iPhone', content = '<p>iPhone 16 / 15 / 14 系列 | 支持 | 海外版及港澳版支持 eSIM</p><p>iPhone 13 / 12 / 11 / XS / XR 系列 | 部分支持 | 国行版本为双实体卡槽，不支持 eSIM</p><p>iPhone X / 8 及更早机型 | 不支持</p>' WHERE id = 9100000000000003161;
UPDATE li_article SET title = 'Samsung Galaxy', content = '<p>Galaxy S24 / S23 / S22 / S21 系列 | 支持 | 海外版支持 eSIM</p><p>Galaxy Z Fold / Z Flip 系列 | 部分支持 | 国行版本请以拨号 *#06# 显示 EID 为准</p>' WHERE id = 9100000000000003162;

UPDATE li_article SET create_time = IF(create_time IS NULL, @lr_demo_ts, TIMESTAMP(CONCAT(DATE(@lr_demo_ts), ' ', TIME(create_time))))
WHERE id BETWEEN 9100000000000003100 AND 9100000000000003199
  AND (create_time IS NULL OR DATE(create_time) <> DATE(@lr_demo_ts));

SELECT id, title FROM li_article WHERE id BETWEEN 9100000000000003100 AND 9100000000000003199 ORDER BY id;
