# 上线检查清单

首次上生产（P4 门禁）前逐项核对，结论与核对人写在行尾。来源：P1/P2 裁决（Project `docs/domain-design.md` §16–17）、P4 生产基线（delivery-master-plan §3.6）。

| # | 项 | 怎么核 |
|---|----|--------|
| 1 | 覆盖 `JASYPT_ENCRYPTOR_PASSWORD`（上游默认 `lili`） | 生产密钥管理里有该变量；现无 `ENC(` 密文依赖默认口令（README 密钥表） |
| 2 | 生产库账号能建触发器 | DBA 确认 `log_bin_trust_function_creators=1`（开 binlog 时建触发器必需）或账号有 `TRIGGER`+`SUPER`；空库跑一遍 Flyway，`lr_flyway_schema_history` 全部 success |
| 3 | 生产 profile 不装模拟实现 | 不激活 `dev`/`test`；启动日志无 `mock-shape-*`、`MockFxRateSource`（装上即启动失败，`ProductionSafetyGate`） |
| 4 | 每个启用供应商都有真适配器、过契约套件 | `SupplierAdapterContractTest` 对真适配器全绿；`lr_supplier.adapter_key` 不含 `mock-` |
| 5 | 汇率来源为真来源 | 后台「定价与汇率」`fxSource` 不是 mock；同步任务有成功记录 |
| 6 | 退款规则为客户确认值 | `lr_refund_rule` 不是 dev 默认规则（`liroam/dev-seed/refund-rules.sql` 只给 dev/test） |
| 6a | 原路退款 | 启动日志与装配里 `ShellRefundGateway` 是壳实现（不是 `OfflineRefundGateway`）；微信退款回调地址公网可达；沙箱按余额、支付宝、微信各退一单（含一笔部分退款）：退款单「退款中」→「已退款」，壳 `li_refund_log.is_refund=1`、买家资金到账；告警 `REFUND_FAILED`（严重）、`REFUND_PENDING_STALE` 接值班。本期不做真实扣款 / 退款（用户决定），本机只验余额全链；支付宝 / 微信只有单测（`AliPayPluginRefundTest` 证书模式验签、`WechatRefundNotifyTest` 回调验签解密） |
| 7 | 演示数据未进生产库 | 生产库无 `SUP_A`/`SUP_B` 供应商、无 `li_goods.id` 落在 `9100000000000000001–9100000000000009999` |
| 8 | 引用壳列宽 | `ShellReferenceLengthTest` 绿（壳 ID / 单号生成长度 ≤ 64） |
| 9 | 自有接口挂载面 | buyer-api 只注册 `/buyer/liroam/**`，manager-api 只注册 `/manager/liroam/**`（`liroam.web.surface`） |
| 10 | worker 只在一个进程开 | 仅 manager-api 设 `LIROAM_WORKER_ENABLED=true` |
| 11 | 支付走真商户号沙箱 | 微信/支付宝商户号与证书进生产密钥管理；沙箱各付一单 → 回调 → `lr_fulfillment_line` 落行 → 交付 → 壳发货；回调失败告警由壳支付日志 + 补偿扫描兜底。2026-11-28 本机用借用商户号联调（只限本机）：微信 Native 出码、支付宝手机网站支付跳到收银台，未付款；支付宝 PC 当面付未签约（`ACQ.ACCESS_FORBIDDEN`），PC 端已改走电脑网站支付（跳转支付宝网页收银台），浏览器验证到收银台，未付款；脚本直接请求会被支付宝判 `FISHING_RISK`，须用浏览器验。回调地址用 http 即可（用户确认，借用项目亦为 http，地址随下单参数透传）。用户决定不做真实小额扣款，上线后遇问题再查。管理端保存支付配置与支付宝 SDK 版本两个闸门已修（`docs/upstream.md`） |
| 11a | 短信 | `SMS_SETTING` 用想象智能自己的「轻游」签名与模板，`isTestModel=false`；发一条验证码能收到；故意填错模板号时买家端提示「短信发送失败，请稍后重试」，后端日志有阿里云返回码；日志只出现脱敏手机号（`138****5678`），不出现验证码（`docs/upstream.md` 改动清单「短信发送失败如实返回、日志脱敏」）；只用阿里云，腾讯云 / 华为云插件仍吞错，启用前须先改 |
| 12 | 运营告警接入值班 | 后台「运营告警」为空或已知；日志平台按 WARN 行关键字 `运维告警[` 配告警；阈值 `alert.*`（默认：重试 ≥3 次、限流 20 次/时、人工待办 20 条或 24 小时、轮询滞后 30 分、回写失败 3 次、调价建议积压 24 小时；有待确认调价建议即报 `REPRICE_PENDING`）按业务量复核 |
| 13 | 备份与恢复演练 | 生产：全量备份 + binlog 增量，保留期写明；上线前在隔离库做一次恢复演练（口径同 `node scripts/dev.mjs restore-drill`：逐表行数、触发器数一致），记录用时 |
| 14 | 回滚预案 | 版本迁移只增不改（`AdditiveMigrationsTest` 绿），上一版应用可直接跑在新库上；回滚 = 换回上一版镜像，不回滚库；删列/改型须拆两次发布并单独评审。步骤与本机演练记录见 `ops-runbook.md`「应用版本回滚」「数据回滚」；上线前在预发按同一步骤演练一次 |
| 15 | 含号码卡开关 | `sell.numbered_sku_enabled` 维持关闭，除非已确认号码卡的合规与供应商实名流程 |
| 16 | 实体卡物流公司 | 壳「物流公司」里启用实际合作的快递（实体卡录物流从这里选）；店铺发货地址已配 |
| 17 | 物流轨迹查询通道 | 后台台账「发货设置」轨迹来源为 `shell`（不是 `mock`）；壳系统设置里的物流设置（`LOGISTICS_SETTING`）配好快递鸟或快递100 的真账号（密钥只进生产配置）；用一张已寄出的实体卡在买家卡详情看到轨迹 |
| 18 | 多运单发货口径 | 「发货设置」多运单处理与运营确认一致：默认「转人工」；选「按运单分包发货」前先在测试店铺走通一单多运单的分包发货与买家收货 |
| 19 | 纯软卡 | 只对资费表有「纯软件卡 Profile」卡费、且已确认软卡写卡流程（凭证格式、买家设备）的卡产品「开卖软卡」；软卡商品详情写明需自备软卡设备 |
| 20 | 佣金策略为客户确认值 | 后台「佣金策略」不是 demo 的 `DEFAULT`（实付 10%、80/20、T+0）；结算天数、锚点、提现审批、最低提现 `commission.withdraw_min_fen` 按合同；dev 的「买家锁客到自己」只在演示库（`deploy/dev-demo-commission.sql`） |
| 21 | 对账单来源 | 支付渠道日对账单（CSV 列 `order_sn,trade_no,amount`）与供应商账单格式经财务 / 供应商确认，每天上传；「财务 › 日对账」告警 `PAYMENT_RECON_MISSING` 接值班 |
| 22 | 到期短信 | `notify.expiry_sms_enabled` 保持关闭，除非已接短信端口 `MemberSms` 的真实现并确认模板 |
| 23 | 值班手册 | 值班人读过 `ops-runbook.md`；告警推送按其「值班与分级」配好（`[CRITICAL]` 加急）；轮值表与升级联系人写进手册 |
| 24 | 库容量阈值 | `alert.db_capacity_mb` 改成生产实例实际配额（默认 20480 MB）；「运维概览」占比正常 |
| 25 | 数据密钥轮换可行 | 生产密钥管理能新增 `LIROAM_DATA_KEY_Vn` 并滚动重启；在预发按手册走一遍 新增 → 重加密 → 下线旧版本，「运维概览」无无法解密行 |
| 26 | 渠道真适配器 | 每个启用渠道的 `lr_channel.adapter_key` 不含 `mock-`（生产 profile 装到模拟渠道即启动失败）；小红书 / 京东真适配器按真实报文过 拉单 → 回传 → 日对账 |
| 27 | 部署地址与回调 | 壳「系统设置」`BASE_SETTING` 的 PC / H5 静态页地址、`CONNECT_SETTING` 联合登录回调与 PC / H5 地址、支付宝 `ALIPAY_PAYMENT.callbackUrl`（及微信支付回调）填生产域名；迁移只把上游演示站 `*.pickmall.cn` 清空，空值上线会让分享链接、第三方登录与支付回调失效。前端：仓内 `config.js` / IM `.env` 不含部署地址，PC 三端构建后用 `LIROAM_DEPLOY_*` 变量执行 `node scripts/ui-config.mjs <端> <dist>/config.js`（README「密钥与环境变量」），打开三端页面 Network 里请求都打到生产接口域名；IM 若启用，构建时在环境里设 `VUE_APP_API_BASE_URL` / `_WEB_SOCKET_URL` / `_BUYER` / `_SELLER` / `_PC_URL` / `_PC_STORE` |
| 27a | 新买家站静态页地址 | `BASE_SETTING.staticPageAddress`（及有 H5 时的 `staticPageWapAddress`）、`CONNECT_SETTING.pc` / `.wap` 指向 **新站** `apps/buyer-web` 域名，不是 Lilishop PC 买家端；支付宝电脑网站支付回跳为 `staticPageAddress` + `/payDone`（新站已实现）。切换前本机 `dev-seed` 默认仍写老 PC 端口，演练时在管理端改为新站 URL。步骤见 `ops-runbook.md`「新买家站切换」与 store `docs/ws14-local-switch-drill.md` |
| 28 | 登录滑块素材 | `li_verification_source` 至少 1 张背景（`RESOURCE`）、2 张拼块（`SLIDER`）；用 `deploy/dev-assets/verification/` 的轻游素材上传自有 OSS 后在后台「验证码资源」录入生产地址 `https://<自有 OSS 或 CDN 域名>/verification/{bg-1..6.jpg, slider-1..4.png}`（须公网 https，浏览器与后端进程都能下载；本机用的 `http://localhost:39887/static/...` 与 `dev-seed.sql` 都不能进生产）；后台「验证码资源」页图片能显示，三端登录页滑块能出图并通过 |
| 29 | 上游图床残留 | 迁移已换走会员等级 / 权益 / 付费会员图标、等级卡、admin 头像、平台首页装修图（`V202611261300`～`1320`），登录滑块见 #28。仍须人工迁移（迁移不代填，因为海报由 H5 / 小程序端下载后画进 canvas，要求公网 https 绝对地址且域名在小程序 downloadFile 白名单内）：① #30 换好自有 OSS 后，在后台分销设置上传轻游的邀请卡背景（`DISTRIBUTION_INVITE_CARD_SETTING.backgroundImage`）、推广海报背景（`DISTRIBUTION_PROMOTION_POSTER_SETTING.backgroundImage`）、招募海报背景（`DISTRIBUTION_RECRUIT_SETTING.posterBackground`）并保存；② H5 装修若启用，商品与图片换真实内容；③ 代码未读的旧表 `li_paid_member_setting`（付费会员实际读 `li_setting.PAID_MEMBER_SETTING`）仍存上游图标，生产库不导入或清空。核验：`SELECT id FROM li_setting WHERE id <> 'OSS_SETTING' AND setting_value LIKE '%lilishop-oss%'` 无结果，且 `li_page_data`、`li_member_grade`、`li_member_benefit`、`li_verification_source` 按同一关键字查也无结果；H5 / 小程序生成一张邀请卡与推广海报，背景正常 |
| 30 | 文件存储 | 壳「系统设置」`OSS_SETTING` 换自有 OSS 的桶、地域与账号（基线里是上游 `lilishop-oss` 桶及其凭证，凭证只进生产配置）；后台上传一张图能在三端打开 |
| 31 | 站内素材可访问 | 库里装修、会员图标、等级卡等按根路径 `/liroam/...` 引用：PC 三端打包自带（`public/liroam/`）；H5（uni-app，不在本仓）所在域名也要能访问同一路径（同域反代到买家 PC 静态资源或拷一份），否则 H5 首页横幅与商品占位图是破图 |
| 32 | 新买家站对外地址与客服 | 部署环境设 `NUXT_SITE_URL=https://<生产域名>`（canonical、分享卡片、`sitemap.xml` 用它）；`NUXT_PUBLIC_SUPPORT_HOURS` / `NUXT_PUBLIC_SUPPORT_PHONE` / `NUXT_PUBLIC_SUPPORT_CHAT_URL` 填客户确认的客服时间与方式（未配不显示）；打开 `/robots.txt`、`/sitemap.xml` 地址是生产域名 |
| 32a | 新买家站 API 与切换验收 | 构建 / 运行时设 `NUXT_PUBLIC_BUYER_API_URL` 为生产 buyer-api；`node scripts/dev.mjs health` 或预发等价检查新站 200 且请求打到 buyer-api；切换后停老 PC 买家端部署；`GET /buyer/liroam/destinations` 匿名可用且页面无供应商名；手机与 PC 各走通搜目的地 → 套餐 → 余额或沙箱支付 → 我的卡 |
| 33 | 帮助中心内容 | 迁移后删 Redis `{ARTICLE_CATEGORY}_`（文章分类树缓存不过期）；运营在「文章管理」的帮助中心各分类发布正文并打开「展示」；「设备兼容」按品牌各发一篇（每行「机型 \| 支持情况 \| 说明」），机型清单来自客户 / 供应商确认，不用演示品牌；生产库无 `li_article.id` 落在 `9100000000000003100–9100000000000003199`（`deploy/dev-demo-help.sql` 演示文章） |
| 34 | 支付方式去余额 | 壳「系统设置」`PAYMENT_SUPPORT` 各端去掉 `WALLET`（本机保留余额支付便于联调）；后台「设置 › 系统设置 › 功能开关」里「预存款」保持关闭（充值 / 提现接口返回「该功能暂未开放」） |
| 35 | 商品自营免审、底座功能开关 | `GOODS_SETTING.goodsCheck` 与 `selfOperatedGoodsCheck` 按运营定的审核口径（基线 `selfOperatedGoodsCheck=false`，自营店发布免审）；「功能开关」逐项与功能地图一致（IM、售后、积分、优惠券、多店等默认关，`mini-program` 开启），切换记录在 `lr_audit_log`（`SHELL_FEATURE_SWITCH`） |
| 36 | 拉卡拉央行持牌一清收单与「支付通道与路由」 | **合规边界**：拉卡拉持有中国人民银行《支付业务许可证》（互联网支付、银行卡收单），资金由持牌机构按监管备付金规则直接一清结算至想象智能（济南）有限公司对公账户，严禁接入任何无牌四方聚合/二清代收平台。**上线核对**：① 在拉卡拉商户控台报备生产服务器固定公网出口 IP 白名单，确认 `baseUrl=https://s2.lakala.com`、`822...` 商户号、`D9...` 终端号、OP000... AppID、证书序列号、商户 RSA 私钥 PEM 与拉卡拉 V3 网关验签 `.cer` 证书已通过后台「设置 › 系统设置 › 支付通道与路由」加密录入（`lr_payment_channel_config.secret_cipher` 非空、接口只回掩码、生产日志零密钥明文）；② `notifyUrl` 设为公网 HTTPS `https://<生产 buyer-api 域名>/buyer/payment/cashierCallback/notify/LAKALA` 且外网免登录可达；③ 点击后台「连通性自检」（`POST /manager/liroam/payment-routing/channels/LAKALA/probe`）返回验签通过（`lastProbeOk=true`）；④ 生产环境 `LIROAM_PAYMENT_MOCK_ENABLED` 未开启（通道列表不含 `MOCK`），路由矩阵核对 `PC` / `H5` 各支付方式指向目标真实通道，`WECHAT_MP` 仅开启 `WECHAT`（`ALIPAY`、`UNIONPAY`、`WALLET` 关闭）；⑤ 买家端（`apps/buyer-web` 与小程序）收银台界面及 `/buyer/payment/cashier/**` 响应零「拉卡拉 / lakala」字样；用真实 0.01/小额订单走通支付 → 回调出卡 → 原路退款闭环 |
| 37 | 微信小程序 `liroam-miniprogram` 提审、域名与发货管理 | ① **正式凭证切换**：在微信公众平台注册想象智能（济南）有限公司主体正式小程序，将正式 AppID / AppSecret 录入后台「设置 › 信任登录」`WECHAT_CONNECT` 的 `WECHAT_MP` 项（严禁将本机开发借调的 `project.private.config.json` 或测试凭证带入生产）；② **备案与类目**：完成域名 ICP 备案与微信小程序备案，选定合规服务类目；③ **合法域名白名单**：在微信公众平台「开发管理 › 开发设置 › 服务器域名」配置生产 HTTPS 域名（`request` 合法域名含生产 `buyer-api` 域名，`uploadFile` / `downloadFile` 合法域名含自有 OSS/CDN 域名以便装卡海报与分销海报下载）；④ **半屏收银与隐私指引**：确认 `app.json` 中 `embeddedAppIdList` 含拉卡拉半屏收银台小程序 `wx889424d565967811` 并在微信公众平台完成半屏小程序调用申请，后台填写并审核通过《用户隐私保护指引》（覆盖手机号、剪贴板、相册写入权限，`__usePrivacyCheck__: true`）；⑤ **组件额度与虚拟发货**：在微信公众平台「付费管理」开通并充值「手机号快速验证组件」调用额度（短信登录作为无额度兜底）；确认微信公众平台「小程序发货信息管理服务」已开启、后台功能开关 `mini-program` 为启用态、真实小程序支付单出卡后 `WechatMPServiceImpl`（直连单凭 `receivable_no`、拉卡拉聚合单凭 `lr_payment_attempt.acc_trade_no`）自动调用 `wxa/sec/order/upload_shipping_info` 上报虚拟商品发货成功且后台「运营 › 小程序订单」无异常积压 |
