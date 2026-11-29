-- 本机演示帮助文章：只由 `node scripts/dev.mjs demo` 执行，幂等；不得进入任何正式环境迁移。
-- 分类由迁移 *__help_article_categories.sql 建好（帮助中心 9100000000000003000 及其子分类）；这里只放演示正文，正式内容由运营在后台「文章管理」发布。
-- 设备兼容：一篇文章 = 一个品牌，每行「机型 | 支持情况 | 说明」（支持 / 部分支持 / 不支持）；这里全是演示品牌、演示机型，不代表任何真实手机。

SET NAMES utf8mb4 COLLATE utf8mb4_general_ci;

SET @lr_demo_ts := '2026-11-26 12:00:00';
INSERT IGNORE INTO li_article (id, create_by, create_time, delete_flag, category_id, content, sort, title, type, open_status) VALUES
    (9100000000000003101, 'liroam', @lr_demo_ts, b'0', '9100000000000003009',
     '<p>eSIM 是写进手机里的电子卡，付款后在线发码，扫码即可安装；实体卡需要寄送，插卡使用。</p><p>（演示文章，正式内容由运营发布）</p>', 1, 'eSIM 和实体卡有什么区别？', 'OTHER', b'1'),
    (9100000000000003102, 'liroam', @lr_demo_ts, b'0', '9100000000000003009',
     '<p>付款成功后可在我的卡查看安装二维码。</p><p>（演示文章，正式内容由运营发布）</p>', 2, '付款后在哪里查看 eSIM？', 'OTHER', b'1'),
    (9100000000000003103, 'liroam', @lr_demo_ts, b'0', '9100000000000003009',
     '<p>在我的卡查看用量，可续费或加包。</p><p>（演示文章，正式内容由运营发布）</p>', 3, '流量用完了怎么办？', 'OTHER', b'1'),
    (9100000000000003111, 'liroam', @lr_demo_ts, b'0', '9100000000000003002',
     '<h2>安装步骤</h2><ol><li>连接 Wi-Fi</li><li>打开手机设置里的添加 eSIM</li><li>扫描我的卡里的二维码</li></ol><p>（演示文章，正式内容由运营发布）</p>', 1, '如何安装 eSIM？', 'OTHER', b'1'),
    (9100000000000003121, 'liroam', @lr_demo_ts, b'0', '9100000000000003003',
     '<p>登录后在我的卡选择这张卡，即可查看剩余流量与有效期。</p><p>（演示文章，正式内容由运营发布）</p>', 1, '怎么查看剩余流量？', 'OTHER', b'1'),
    (9100000000000003131, 'liroam', @lr_demo_ts, b'0', '9100000000000003004',
     '<p>在我的订单找到订单申请售后，具体规则以购买须知为准。</p><p>（演示文章，正式内容由运营发布）</p>', 1, '如何申请退款？', 'OTHER', b'1'),
    (9100000000000003141, 'liroam', @lr_demo_ts, b'0', '9100000000000003005',
     '<p>在其他平台购买的卡，可在我的卡用订单信息认领后查看。</p><p>（演示文章，正式内容由运营发布）</p>', 1, '在其他平台买的卡怎么查看？', 'OTHER', b'1'),
    (9100000000000003151, 'liroam', @lr_demo_ts, b'0', '9100000000000003006',
     '<p>请确认已打开这张卡的移动数据与数据漫游。</p><p>（演示文章，正式内容由运营发布）</p>', 1, '到达后无法上网怎么办？', 'OTHER', b'1'),
    (9100000000000003161, 'liroam', @lr_demo_ts, b'0', '9100000000000003001',
     '<p>演示机型 A1 | 支持</p><p>演示机型 A2 | 部分支持 | 仅部分地区版本</p><p>演示机型 A3 | 不支持</p>', 1, '演示品牌甲', 'OTHER', b'1'),
    (9100000000000003162, 'liroam', @lr_demo_ts, b'0', '9100000000000003001',
     '<p>演示机型 B1 | 支持</p><p>演示机型 B2 | 支持</p>', 2, '演示品牌乙', 'OTHER', b'1');
-- INSERT IGNORE 不覆盖已有正文：演示号段按本文件口径重写（符号收敛后可反复 demo）
UPDATE li_article SET content = '<p>付款成功后可在我的卡查看安装二维码。</p><p>（演示文章，正式内容由运营发布）</p>' WHERE id = 9100000000000003102;
UPDATE li_article SET content = '<p>在我的卡查看用量，可续费或加包。</p><p>（演示文章，正式内容由运营发布）</p>' WHERE id = 9100000000000003103;
UPDATE li_article SET content = '<h2>安装步骤</h2><ol><li>连接 Wi-Fi</li><li>打开手机设置里的添加 eSIM</li><li>扫描我的卡里的二维码</li></ol><p>（演示文章，正式内容由运营发布）</p>' WHERE id = 9100000000000003111;
UPDATE li_article SET content = '<p>登录后在我的卡选择这张卡，即可查看剩余流量与有效期。</p><p>（演示文章，正式内容由运营发布）</p>' WHERE id = 9100000000000003121;
UPDATE li_article SET content = '<p>在我的订单找到订单申请售后，具体规则以购买须知为准。</p><p>（演示文章，正式内容由运营发布）</p>' WHERE id = 9100000000000003131;
UPDATE li_article SET content = '<p>在其他平台购买的卡，可在我的卡用订单信息认领后查看。</p><p>（演示文章，正式内容由运营发布）</p>' WHERE id = 9100000000000003141;

UPDATE li_article SET create_time = IF(create_time IS NULL, @lr_demo_ts, TIMESTAMP(CONCAT(DATE(@lr_demo_ts), ' ', TIME(create_time))))
WHERE id BETWEEN 9100000000000003100 AND 9100000000000003199
  AND (create_time IS NULL OR DATE(create_time) <> DATE(@lr_demo_ts));

SELECT id, title FROM li_article WHERE id BETWEEN 9100000000000003100 AND 9100000000000003199 ORDER BY id;
