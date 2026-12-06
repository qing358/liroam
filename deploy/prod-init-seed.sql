-- 轻游 Liroam 生产环境初始化种子（在导入 shop/docker/init/mysql/lilishop.sql 之后执行，幂等，不含任何明文密钥）
-- 运行时可通过会话变量 @liroam_aliyun_ak / @liroam_aliyun_sk 注入阿里云 OSS 与短信 AK/SK；未设置时不覆盖已有密钥。

SET NAMES utf8mb4;

-- 1. 生产环境强制关闭登录滑块服务端旁路（严禁开启 loginBypassEnabled）
UPDATE li_setting
SET setting_value = JSON_SET(setting_value, '$.loginBypassEnabled', false, '$.watermark', '轻游 Liroam')
WHERE id = 'VERIFICATION_SETTING';

-- 2. 分销精选分享模板去掉上游装饰符号
UPDATE li_setting
SET setting_value = REPLACE(setting_value, '✨', '')
WHERE id = 'DISTRIBUTION_FEATURED_GOODS_SETTING' AND INSTR(setting_value, '✨') > 0;

-- 3. 登录滑块验证码素材（已上传至青岛自有 OSS https://liroam.oss-cn-qingdao.aliyuncs.com/verification/）
DELETE FROM `li_verification_source`
WHERE resource LIKE 'https://lilishop-oss.oss-cn-beijing.aliyuncs.com/%';

INSERT INTO `li_verification_source` (id, create_by, create_time, delete_flag, name, resource, type) VALUES
  (1999000000000000001, 'liroam', '2026-11-26 13:10:00', b'0', '轻游背景1', 'https://liroam.oss-cn-qingdao.aliyuncs.com/verification/bg-1.jpg', 'RESOURCE'),
  (1999000000000000002, 'liroam', '2026-11-26 13:10:00', b'0', '轻游背景2', 'https://liroam.oss-cn-qingdao.aliyuncs.com/verification/bg-2.jpg', 'RESOURCE'),
  (1999000000000000003, 'liroam', '2026-11-26 13:10:00', b'0', '轻游背景3', 'https://liroam.oss-cn-qingdao.aliyuncs.com/verification/bg-3.jpg', 'RESOURCE'),
  (1999000000000000004, 'liroam', '2026-11-26 13:10:00', b'0', '轻游背景4', 'https://liroam.oss-cn-qingdao.aliyuncs.com/verification/bg-4.jpg', 'RESOURCE'),
  (1999000000000000005, 'liroam', '2026-11-26 13:10:00', b'0', '轻游背景5', 'https://liroam.oss-cn-qingdao.aliyuncs.com/verification/bg-5.jpg', 'RESOURCE'),
  (1999000000000000006, 'liroam', '2026-11-26 13:10:00', b'0', '轻游背景6', 'https://liroam.oss-cn-qingdao.aliyuncs.com/verification/bg-6.jpg', 'RESOURCE'),
  (1999000000000000007, 'liroam', '2026-11-26 13:10:00', b'0', '轻游拼块1', 'https://liroam.oss-cn-qingdao.aliyuncs.com/verification/slider-1.png', 'SLIDER'),
  (1999000000000000008, 'liroam', '2026-11-26 13:10:00', b'0', '轻游拼块2', 'https://liroam.oss-cn-qingdao.aliyuncs.com/verification/slider-2.png', 'SLIDER'),
  (1999000000000000009, 'liroam', '2026-11-26 13:10:00', b'0', '轻游拼块3', 'https://liroam.oss-cn-qingdao.aliyuncs.com/verification/slider-3.png', 'SLIDER'),
  (1999000000000000010, 'liroam', '2026-11-26 13:10:00', b'0', '轻游拼块4', 'https://liroam.oss-cn-qingdao.aliyuncs.com/verification/slider-4.png', 'SLIDER')
ON DUPLICATE KEY UPDATE
  resource = VALUES(resource),
  delete_flag = VALUES(delete_flag);

-- 4. 生产主站域名（https://mymanyou.com）、API 域名（https://api.mymanyou.com）与备案信息
UPDATE li_setting
SET setting_value = JSON_SET(
  setting_value,
  '$.siteName', '轻游 Liroam',
  '$.companyName', '想象智能（济南）有限公司',
  '$.icp', '鲁ICP备2026053558号-2',
  '$.staticPageAddress', 'https://mymanyou.com',
  '$.staticPageWapAddress', 'https://mymanyou.com'
)
WHERE id = 'BASE_SETTING';

UPDATE li_setting
SET setting_value = JSON_SET(setting_value, '$.callbackUrl', 'https://api.mymanyou.com', '$.pc', 'https://mymanyou.com', '$.wap', 'https://mymanyou.com')
WHERE id = 'CONNECT_SETTING';

UPDATE li_setting
SET setting_value = JSON_SET(setting_value, '$.callbackUrl', 'https://api.mymanyou.com')
WHERE id = 'ALIPAY_PAYMENT';

-- 5. 分销海报、邀请卡与招募协议生产基线
UPDATE li_setting
SET setting_value = JSON_SET(
  setting_value,
  '$.backgroundImage', 'https://liroam.oss-cn-qingdao.aliyuncs.com/verification/bg-1.jpg',
  '$.slogan', '出境上网选轻游，邀好友共享便捷漫游'
)
WHERE id = 'DISTRIBUTION_PROMOTION_POSTER_SETTING';

UPDATE li_setting
SET setting_value = JSON_SET(
  setting_value,
  '$.backgroundImage', 'https://liroam.oss-cn-qingdao.aliyuncs.com/verification/bg-2.jpg',
  '$.slogan', '诚邀加入轻游推广伙伴计划'
)
WHERE id = 'DISTRIBUTION_INVITE_CARD_SETTING';

UPDATE li_setting
SET setting_value = JSON_SET(
  setting_value,
  '$.posterBackground', 'https://liroam.oss-cn-qingdao.aliyuncs.com/verification/bg-1.jpg',
  '$.agreementContent', '<h3>轻游推广伙伴合作协议</h3><p>欢迎申请加入由想象智能（济南）有限公司运营的轻游（Liroam）推广伙伴计划。提交申请即表示您已阅读并同意遵守以下合作条款：</p><ol><li><strong>合规推广义务</strong>：推广伙伴应如实介绍轻游旅行通信卡的覆盖国家或地区、流量额度、有效天数、实名要求及终端兼容性，不得夸大宣传、虚假承诺或冒用官方客服名义开展经营活动。</li><li><strong>佣金计算与结算</strong>：推广佣金以平台公示并生效的佣金策略为准，按被推荐买家的有效履约实付金额核算；处于结算观察期内的佣金计入待结算余额，期满无售后争议后自动转为可提现余额。</li><li><strong>退款冲回规则</strong>：若被推荐订单在履约前后发生全额或部分退款，对应已计提或待结算的推广佣金将按退款比例自动生成冲正流水并扣减余额。</li><li><strong>提现与合规</strong>：推广伙伴达到最低起提金额后可提交提现申请，经平台审核通过后打款至本人实名收款账户；如有恶意刷单、套取佣金或损害轻游品牌声誉的行为，平台有权清退资格并追回违规收益。</li></ol>'
)
WHERE id = 'DISTRIBUTION_RECRUIT_SETTING';

-- 6. 阿里云 OSS（青岛 liroam bucket）与阿里云短信（签名：想象智能济南 / 模板：SMS_340450007）非敏感参数基线
-- 若执行时传入了会话变量 @liroam_aliyun_ak / @liroam_aliyun_sk，则一并写入 AK/SK；未传时保持原值。
UPDATE li_setting
SET setting_value = JSON_SET(
  setting_value,
  '$.type', 'ALI_OSS',
  '$.aliyunOSSBucketName', 'liroam',
  '$.aliyunOSSEndPoint', 'oss-cn-qingdao.aliyuncs.com',
  '$.aliyunOSSAccessKeyId', IF(COALESCE(@liroam_aliyun_ak, '') <> '', @liroam_aliyun_ak, JSON_UNQUOTE(JSON_EXTRACT(setting_value, '$.aliyunOSSAccessKeyId'))),
  '$.aliyunOSSAccessKeySecret', IF(COALESCE(@liroam_aliyun_sk, '') <> '', @liroam_aliyun_sk, JSON_UNQUOTE(JSON_EXTRACT(setting_value, '$.aliyunOSSAccessKeySecret')))
)
WHERE id = 'OSS_SETTING';

UPDATE li_setting
SET setting_value = JSON_SET(
  setting_value,
  '$.type', 'ALI',
  '$.signName', '想象智能济南',
  '$.loginTemplateCode', 'SMS_340450007',
  '$.registerTemplateCode', 'SMS_340450007',
  '$.findPasswordTemplateCode', 'SMS_340450007',
  '$.walletPasswordTemplateCode', 'SMS_340450007',
  '$.payPasswordTemplateCode', 'SMS_340450007',
  '$.isTestModel', 'false',
  '$.accessKeyId', IF(COALESCE(@liroam_aliyun_ak, '') <> '', @liroam_aliyun_ak, JSON_UNQUOTE(JSON_EXTRACT(setting_value, '$.accessKeyId'))),
  '$.accessSecret', IF(COALESCE(@liroam_aliyun_sk, '') <> '', @liroam_aliyun_sk, JSON_UNQUOTE(JSON_EXTRACT(setting_value, '$.accessSecret')))
)
WHERE id = 'SMS_SETTING';
