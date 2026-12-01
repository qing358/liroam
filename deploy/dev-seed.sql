-- 本机演示配置：只由 scripts/dev.mjs up 对本机 liroam 专用库执行，幂等；不得进入任何正式环境迁移。

-- 基线 / 演示库「创建/更新」日期统一到 2026-11-26（保留原时分秒）；只改 create_time / update_time，不动 last_exec_time 等业务时间。
-- 空库建库读改写后的 shop/docker/init/mysql/lilishop.sql；已有本机库靠下面 UPDATE 在每次 up 时对齐。
SET @lr_seed_day := '2026-11-26';
UPDATE li_admin_user SET
  create_time = IF(create_time IS NULL, create_time, TIMESTAMP(CONCAT(@lr_seed_day, ' ', TIME(create_time)))),
  update_time = IF(update_time IS NULL, update_time, TIMESTAMP(CONCAT(@lr_seed_day, ' ', TIME(update_time))))
WHERE (create_time IS NOT NULL AND DATE(create_time) <> @lr_seed_day)
   OR (update_time IS NOT NULL AND DATE(update_time) <> @lr_seed_day);
UPDATE li_goods_unit SET
  create_time = IF(create_time IS NULL, create_time, TIMESTAMP(CONCAT(@lr_seed_day, ' ', TIME(create_time)))),
  update_time = IF(update_time IS NULL, update_time, TIMESTAMP(CONCAT(@lr_seed_day, ' ', TIME(update_time))))
WHERE (create_time IS NOT NULL AND DATE(create_time) <> @lr_seed_day)
   OR (update_time IS NOT NULL AND DATE(update_time) <> @lr_seed_day);
UPDATE li_after_sale_reason SET
  create_time = IF(create_time IS NULL, create_time, TIMESTAMP(CONCAT(@lr_seed_day, ' ', TIME(create_time)))),
  update_time = IF(update_time IS NULL, update_time, TIMESTAMP(CONCAT(@lr_seed_day, ' ', TIME(update_time))))
WHERE (create_time IS NOT NULL AND DATE(create_time) <> @lr_seed_day)
   OR (update_time IS NOT NULL AND DATE(update_time) <> @lr_seed_day);
UPDATE li_article SET
  create_time = IF(create_time IS NULL, create_time, TIMESTAMP(CONCAT(@lr_seed_day, ' ', TIME(create_time)))),
  update_time = IF(update_time IS NULL, update_time, TIMESTAMP(CONCAT(@lr_seed_day, ' ', TIME(update_time))))
WHERE id < 9100000000000000000
  AND ((create_time IS NOT NULL AND DATE(create_time) <> @lr_seed_day)
    OR (update_time IS NOT NULL AND DATE(update_time) <> @lr_seed_day));
UPDATE li_article_category SET
  create_time = IF(create_time IS NULL, create_time, TIMESTAMP(CONCAT(@lr_seed_day, ' ', TIME(create_time)))),
  update_time = IF(update_time IS NULL, update_time, TIMESTAMP(CONCAT(@lr_seed_day, ' ', TIME(update_time))))
WHERE id < 9100000000000000000
  AND ((create_time IS NOT NULL AND DATE(create_time) <> @lr_seed_day)
    OR (update_time IS NOT NULL AND DATE(update_time) <> @lr_seed_day));
UPDATE li_distribution_grade SET
  create_time = IF(create_time IS NULL, create_time, TIMESTAMP(CONCAT(@lr_seed_day, ' ', TIME(create_time)))),
  update_time = IF(update_time IS NULL, update_time, TIMESTAMP(CONCAT(@lr_seed_day, ' ', TIME(update_time))))
WHERE (create_time IS NOT NULL AND DATE(create_time) <> @lr_seed_day)
   OR (update_time IS NOT NULL AND DATE(update_time) <> @lr_seed_day);
UPDATE li_logistics SET
  create_time = IF(create_time IS NULL, create_time, TIMESTAMP(CONCAT(@lr_seed_day, ' ', TIME(create_time)))),
  update_time = IF(update_time IS NULL, update_time, TIMESTAMP(CONCAT(@lr_seed_day, ' ', TIME(update_time))))
WHERE (create_time IS NOT NULL AND DATE(create_time) <> @lr_seed_day)
   OR (update_time IS NOT NULL AND DATE(update_time) <> @lr_seed_day);
UPDATE li_member_benefit SET
  create_time = IF(create_time IS NULL, create_time, TIMESTAMP(CONCAT(@lr_seed_day, ' ', TIME(create_time)))),
  update_time = IF(update_time IS NULL, update_time, TIMESTAMP(CONCAT(@lr_seed_day, ' ', TIME(update_time))))
WHERE (create_time IS NOT NULL AND DATE(create_time) <> @lr_seed_day)
   OR (update_time IS NOT NULL AND DATE(update_time) <> @lr_seed_day);
UPDATE li_member_grade SET
  create_time = IF(create_time IS NULL, create_time, TIMESTAMP(CONCAT(@lr_seed_day, ' ', TIME(create_time)))),
  update_time = IF(update_time IS NULL, update_time, TIMESTAMP(CONCAT(@lr_seed_day, ' ', TIME(update_time))))
WHERE (create_time IS NOT NULL AND DATE(create_time) <> @lr_seed_day)
   OR (update_time IS NOT NULL AND DATE(update_time) <> @lr_seed_day);
UPDATE li_menu SET
  create_time = IF(create_time IS NULL, create_time, TIMESTAMP(CONCAT(@lr_seed_day, ' ', TIME(create_time)))),
  update_time = IF(update_time IS NULL, update_time, TIMESTAMP(CONCAT(@lr_seed_day, ' ', TIME(update_time))))
WHERE id < 9100000000000000000
  AND ((create_time IS NOT NULL AND DATE(create_time) <> @lr_seed_day)
    OR (update_time IS NOT NULL AND DATE(update_time) <> @lr_seed_day));
UPDATE li_notice_message SET
  create_time = IF(create_time IS NULL, create_time, TIMESTAMP(CONCAT(@lr_seed_day, ' ', TIME(create_time)))),
  update_time = IF(update_time IS NULL, update_time, TIMESTAMP(CONCAT(@lr_seed_day, ' ', TIME(update_time))))
WHERE (create_time IS NOT NULL AND DATE(create_time) <> @lr_seed_day)
   OR (update_time IS NOT NULL AND DATE(update_time) <> @lr_seed_day);
UPDATE li_page_data SET
  create_time = IF(create_time IS NULL, create_time, TIMESTAMP(CONCAT(@lr_seed_day, ' ', TIME(create_time)))),
  update_time = IF(update_time IS NULL, update_time, TIMESTAMP(CONCAT(@lr_seed_day, ' ', TIME(update_time))))
WHERE (create_time IS NOT NULL AND DATE(create_time) <> @lr_seed_day)
   OR (update_time IS NOT NULL AND DATE(update_time) <> @lr_seed_day);
UPDATE li_paid_member_setting SET
  create_time = IF(create_time IS NULL, create_time, TIMESTAMP(CONCAT(@lr_seed_day, ' ', TIME(create_time)))),
  update_time = IF(update_time IS NULL, update_time, TIMESTAMP(CONCAT(@lr_seed_day, ' ', TIME(update_time))))
WHERE (create_time IS NOT NULL AND DATE(create_time) <> @lr_seed_day)
   OR (update_time IS NOT NULL AND DATE(update_time) <> @lr_seed_day);
UPDATE li_region SET
  create_time = IF(create_time IS NULL, create_time, TIMESTAMP(CONCAT(@lr_seed_day, ' ', TIME(create_time)))),
  update_time = IF(update_time IS NULL, update_time, TIMESTAMP(CONCAT(@lr_seed_day, ' ', TIME(update_time))))
WHERE (create_time IS NOT NULL AND DATE(create_time) <> @lr_seed_day)
   OR (update_time IS NOT NULL AND DATE(update_time) <> @lr_seed_day);
UPDATE li_setting SET
  create_time = IF(create_time IS NULL, create_time, TIMESTAMP(CONCAT(@lr_seed_day, ' ', TIME(create_time)))),
  update_time = IF(update_time IS NULL, update_time, TIMESTAMP(CONCAT(@lr_seed_day, ' ', TIME(update_time))))
WHERE (create_time IS NOT NULL AND DATE(create_time) <> @lr_seed_day)
   OR (update_time IS NOT NULL AND DATE(update_time) <> @lr_seed_day);
UPDATE li_stock_reason SET
  create_time = IF(create_time IS NULL, create_time, TIMESTAMP(CONCAT(@lr_seed_day, ' ', TIME(create_time)))),
  update_time = IF(update_time IS NULL, update_time, TIMESTAMP(CONCAT(@lr_seed_day, ' ', TIME(update_time))))
WHERE (create_time IS NOT NULL AND DATE(create_time) <> @lr_seed_day)
   OR (update_time IS NOT NULL AND DATE(update_time) <> @lr_seed_day);
UPDATE li_store_menu SET
  create_time = IF(create_time IS NULL, create_time, TIMESTAMP(CONCAT(@lr_seed_day, ' ', TIME(create_time)))),
  update_time = IF(update_time IS NULL, update_time, TIMESTAMP(CONCAT(@lr_seed_day, ' ', TIME(update_time))))
WHERE (create_time IS NOT NULL AND DATE(create_time) <> @lr_seed_day)
   OR (update_time IS NOT NULL AND DATE(update_time) <> @lr_seed_day);
UPDATE li_timed_task SET
  create_time = IF(create_time IS NULL, create_time, TIMESTAMP(CONCAT(@lr_seed_day, ' ', TIME(create_time)))),
  update_time = IF(update_time IS NULL, update_time, TIMESTAMP(CONCAT(@lr_seed_day, ' ', TIME(update_time))))
WHERE (create_time IS NOT NULL AND DATE(create_time) <> @lr_seed_day)
   OR (update_time IS NOT NULL AND DATE(update_time) <> @lr_seed_day);
-- 自研菜单 / 帮助分类（Flyway 写入时用 NOW/UTC_TIMESTAMP）在本机演示库同样对齐到种子日。
UPDATE li_menu SET
  create_time = IF(create_time IS NULL, create_time, TIMESTAMP(CONCAT(@lr_seed_day, ' ', TIME(create_time)))),
  update_time = IF(update_time IS NULL, update_time, TIMESTAMP(CONCAT(@lr_seed_day, ' ', TIME(update_time))))
WHERE id >= 9100000000000000000
  AND ((create_time IS NOT NULL AND DATE(create_time) <> @lr_seed_day)
    OR (update_time IS NOT NULL AND DATE(update_time) <> @lr_seed_day));
UPDATE li_article_category SET
  create_time = IF(create_time IS NULL, create_time, TIMESTAMP(CONCAT(@lr_seed_day, ' ', TIME(create_time)))),
  update_time = IF(update_time IS NULL, update_time, TIMESTAMP(CONCAT(@lr_seed_day, ' ', TIME(update_time))))
WHERE id >= 9100000000000003000 AND id < 9100000000000004000
  AND ((create_time IS NOT NULL AND DATE(create_time) <> @lr_seed_day)
    OR (update_time IS NOT NULL AND DATE(update_time) <> @lr_seed_day));

-- 上游自带的本机验收开关：服务端跳过 LOGIN 场景滑块校验，供接口脚本直接登录（前端登录页仍会弹滑块）。
UPDATE li_setting
SET setting_value = JSON_SET(setting_value, '$.loginBypassEnabled', true)
WHERE id = 'VERIFICATION_SETTING';

-- 分销精选分享模板去掉上游 ✨（文案符号规则；Flyway V202611291340 亦收敛，此处供每次 up 幂等对齐已有库）
UPDATE li_setting
SET setting_value = REPLACE(setting_value, '✨', '')
WHERE id = 'DISTRIBUTION_FEATURED_GOODS_SETTING' AND INSTR(setting_value, '✨') > 0;

-- 上游基线 li_verification_source 为空，前端登录滑块无法生成（至少需 1 张 RESOURCE、2 张 SLIDER）。
-- 素材为本仓 deploy/dev-assets/verification/（logo/tools/assets.py 生成），由 dev.mjs 起的 manager-api 以 /static/** 对外，
-- 后台「验证码资源」与后端生成滑块都按 http 下载；只在地址为空或为早期写入的本地文件地址时改写，后台改过的不动。
-- 正式环境上传到自有 OSS（docs/launch-checklist.md）。
-- 早期 dev-seed 写入的上游图床素材（docker 仓 561997f 的 28 行）按 id 与图床前缀删掉。
DELETE FROM `li_verification_source`
WHERE resource LIKE 'https://lilishop-oss.oss-cn-beijing.aliyuncs.com/%'
  AND id IN (1374925624577097728, 1374928342632890368, 1375018973833199616, 1375019001842761728, 1375019029051211776, 1375019056037363712, 1375019091248545792, 1375019124496793600, 1375019153378770944, 1375019191098146816, 1375019231891947520, 1375019260119613440, 1375019287202234368, 1375019324225355776, 1375019354214629376, 1375019402356850688, 1375019434212589568, 1375019466777165824, 1375019499257856000, 1375019533244301312, 1375019562025615360, 1375019589565415424, 1375019614437638144, 1375019769773686784, 1375019802841579520, 1375019834093338624, 1375019863013064704, 1375019899201519616);
INSERT INTO `li_verification_source` (id, create_by, create_time, delete_flag, name, resource, type) VALUES
  (1999000000000000001, 'liroam', '2026-11-26 13:10:00', b'0', '轻游背景1', CONCAT(@liroam_dev_assets, '/verification/bg-1.jpg'), 'RESOURCE'),
  (1999000000000000002, 'liroam', '2026-11-26 13:10:00', b'0', '轻游背景2', CONCAT(@liroam_dev_assets, '/verification/bg-2.jpg'), 'RESOURCE'),
  (1999000000000000003, 'liroam', '2026-11-26 13:10:00', b'0', '轻游背景3', CONCAT(@liroam_dev_assets, '/verification/bg-3.jpg'), 'RESOURCE'),
  (1999000000000000004, 'liroam', '2026-11-26 13:10:00', b'0', '轻游背景4', CONCAT(@liroam_dev_assets, '/verification/bg-4.jpg'), 'RESOURCE'),
  (1999000000000000005, 'liroam', '2026-11-26 13:10:00', b'0', '轻游背景5', CONCAT(@liroam_dev_assets, '/verification/bg-5.jpg'), 'RESOURCE'),
  (1999000000000000006, 'liroam', '2026-11-26 13:10:00', b'0', '轻游背景6', CONCAT(@liroam_dev_assets, '/verification/bg-6.jpg'), 'RESOURCE'),
  (1999000000000000007, 'liroam', '2026-11-26 13:10:00', b'0', '轻游拼块1', CONCAT(@liroam_dev_assets, '/verification/slider-1.png'), 'SLIDER'),
  (1999000000000000008, 'liroam', '2026-11-26 13:10:00', b'0', '轻游拼块2', CONCAT(@liroam_dev_assets, '/verification/slider-2.png'), 'SLIDER'),
  (1999000000000000009, 'liroam', '2026-11-26 13:10:00', b'0', '轻游拼块3', CONCAT(@liroam_dev_assets, '/verification/slider-3.png'), 'SLIDER'),
  (1999000000000000010, 'liroam', '2026-11-26 13:10:00', b'0', '轻游拼块4', CONCAT(@liroam_dev_assets, '/verification/slider-4.png'), 'SLIDER')
ON DUPLICATE KEY UPDATE
  resource = IF(resource IS NULL OR resource = '' OR resource LIKE 'file:%', VALUES(resource), resource),
  delete_flag = VALUES(delete_flag);

-- 上游演示站 *.pickmall.cn 已由 Flyway 清空（V202611261310）；本机填买家 PC 与 buyer-api 的登记地址，运营在本机改过的不动。
-- 本机没有 H5 端，wap 地址留空。
UPDATE li_setting SET setting_value = JSON_SET(setting_value, '$.staticPageAddress', @liroam_buyer_pc)
WHERE id = 'BASE_SETTING' AND JSON_UNQUOTE(JSON_EXTRACT(setting_value, '$.staticPageAddress')) IN ('', 'https://pc-b2b2c.pickmall.cn');
UPDATE li_setting SET setting_value = JSON_SET(setting_value, '$.callbackUrl', @liroam_buyer_api)
WHERE id IN ('CONNECT_SETTING', 'ALIPAY_PAYMENT') AND JSON_UNQUOTE(JSON_EXTRACT(setting_value, '$.callbackUrl')) IN ('', 'https://buyer-api.pickmall.cn');
UPDATE li_setting SET setting_value = JSON_SET(setting_value, '$.pc', @liroam_buyer_pc)
WHERE id = 'CONNECT_SETTING' AND JSON_UNQUOTE(JSON_EXTRACT(setting_value, '$.pc')) IN ('', 'https://pc-b2b2c.pickmall.cn');

-- 清洗壳分销海报、邀请卡与招募设置中的上游 OSS 示例图及占位协议（运营在本机改过的不动）。
UPDATE li_setting SET setting_value = JSON_SET(setting_value, '$.backgroundImage', CONCAT(@liroam_dev_assets, '/verification/bg-1.jpg'))
WHERE id = 'DISTRIBUTION_PROMOTION_POSTER_SETTING'
  AND (JSON_UNQUOTE(JSON_EXTRACT(setting_value, '$.backgroundImage')) = ''
    OR JSON_UNQUOTE(JSON_EXTRACT(setting_value, '$.backgroundImage')) LIKE 'https://lilishop-oss.oss-cn-beijing.aliyuncs.com/%');
UPDATE li_setting SET setting_value = JSON_SET(setting_value, '$.slogan', '出境上网选轻游，邀好友共享便捷漫游')
WHERE id = 'DISTRIBUTION_PROMOTION_POSTER_SETTING'
  AND JSON_UNQUOTE(JSON_EXTRACT(setting_value, '$.slogan')) IN ('', '发现好物，邀请你一起逛逛');

UPDATE li_setting SET setting_value = JSON_SET(setting_value, '$.backgroundImage', CONCAT(@liroam_dev_assets, '/verification/bg-2.jpg'))
WHERE id = 'DISTRIBUTION_INVITE_CARD_SETTING'
  AND (JSON_UNQUOTE(JSON_EXTRACT(setting_value, '$.backgroundImage')) = ''
    OR JSON_UNQUOTE(JSON_EXTRACT(setting_value, '$.backgroundImage')) LIKE 'https://lilishop-oss.oss-cn-beijing.aliyuncs.com/%');
UPDATE li_setting SET setting_value = JSON_SET(setting_value, '$.slogan', '诚邀加入轻游推广伙伴计划')
WHERE id = 'DISTRIBUTION_INVITE_CARD_SETTING'
  AND JSON_UNQUOTE(JSON_EXTRACT(setting_value, '$.slogan')) IN ('', '邀请您成为我的下级分销员');

UPDATE li_setting SET setting_value = JSON_SET(setting_value, '$.posterBackground', CONCAT(@liroam_dev_assets, '/verification/bg-1.jpg'))
WHERE id = 'DISTRIBUTION_RECRUIT_SETTING'
  AND (JSON_UNQUOTE(JSON_EXTRACT(setting_value, '$.posterBackground')) = ''
    OR JSON_UNQUOTE(JSON_EXTRACT(setting_value, '$.posterBackground')) LIKE 'https://lilishop-oss.oss-cn-beijing.aliyuncs.com/%');
UPDATE li_setting SET setting_value = JSON_SET(
  setting_value,
  '$.agreementContent',
  '<h3>轻游推广伙伴合作协议</h3><p>欢迎申请加入由想象智能（济南）有限公司运营的轻游（Liroam）推广伙伴计划。提交申请即表示您已阅读并同意遵守以下合作条款：</p><ol><li><strong>合规推广义务</strong>：推广伙伴应如实介绍轻游旅行通信卡的覆盖国家或地区、流量额度、有效天数、实名要求及终端兼容性，不得夸大宣传、虚假承诺或冒用官方客服名义开展经营活动。</li><li><strong>佣金计算与结算</strong>：推广佣金以平台公示并生效的佣金策略为准，按被推荐买家的有效履约实付金额核算；处于结算观察期内的佣金计入待结算余额，期满无售后争议后自动转为可提现余额。</li><li><strong>退款冲回规则</strong>：若被推荐订单在履约前后发生全额或部分退款，对应已计提或待结算的推广佣金将按退款比例自动生成冲正流水并扣减余额。</li><li><strong>提现与合规</strong>：推广伙伴达到最低起提金额后可提交提现申请，经平台审核通过后打款至本人实名收款账户；如有恶意刷单、套取佣金或损害轻游品牌声誉的行为，平台有权清退资格并追回违规收益。</li></ol>'
)
WHERE id = 'DISTRIBUTION_RECRUIT_SETTING'
  AND (JSON_UNQUOTE(JSON_EXTRACT(setting_value, '$.agreementContent')) = ''
    OR INSTR(JSON_UNQUOTE(JSON_EXTRACT(setting_value, '$.agreementContent')), '我是协议') > 0);

-- 本机开发联调收银路由：启用模拟收单通道 MOCK，并在小程序微信支付尚未配通已就绪真实通道时默认落位到 MOCK（走 direct 即时完结闭环）。
-- 空库首次启动时 lr_payment_* 由随后启动的后端 Flyway 创建，故先检查表是否存在；运营已配通真实 mpAppId 或探针就绪通道的不覆盖。
SET @lr_has_pay_tables := (
  SELECT COUNT(*)
  FROM information_schema.tables
  WHERE table_schema = DATABASE()
    AND table_name IN ('lr_payment_channel_config', 'lr_payment_route')
);

SET @lr_enable_mock_sql := IF(
  @lr_has_pay_tables = 2,
  'INSERT INTO lr_payment_channel_config (channel_code, display_name, enabled, config_json, last_probe_ok, last_probe_msg, updated_by)
   VALUES (''MOCK'', ''本地模拟收单桩'', 1, JSON_OBJECT(), 1, ''本机开发模拟通道已就绪'', ''dev-seed'') AS incoming
   ON DUPLICATE KEY UPDATE
     enabled = 1,
     last_probe_ok = COALESCE(lr_payment_channel_config.last_probe_ok, incoming.last_probe_ok),
     last_probe_msg = COALESCE(lr_payment_channel_config.last_probe_msg, incoming.last_probe_msg)',
  'DO 0'
);
PREPARE lr_stmt FROM @lr_enable_mock_sql;
EXECUTE lr_stmt;
DEALLOCATE PREPARE lr_stmt;

SET @lr_mp_wechat_mock_sql := IF(
  @lr_has_pay_tables = 2,
  'UPDATE lr_payment_route r
   LEFT JOIN lr_payment_channel_config c ON c.channel_code = r.channel_code
   LEFT JOIN li_setting s ON s.id = ''WECHAT_PAYMENT''
   SET r.channel_code = ''MOCK'',
       r.enabled = 1,
       r.updated_by = ''dev-seed''
   WHERE r.terminal = ''WECHAT_MP''
     AND r.payment_method = ''WECHAT''
     AND (
       r.channel_code = ''MOCK''
       OR (
         r.channel_code = ''WECHAT_DIRECT''
         AND COALESCE(JSON_UNQUOTE(JSON_EXTRACT(s.setting_value, ''$.mpAppId'')), '''') = ''''
       )
       OR (
         r.channel_code NOT IN (''MOCK'', ''WECHAT_DIRECT'')
         AND COALESCE(c.last_probe_ok, 0) = 0
       )
     )',
  'DO 0'
);
PREPARE lr_stmt FROM @lr_mp_wechat_mock_sql;
EXECUTE lr_stmt;
DEALLOCATE PREPARE lr_stmt;


