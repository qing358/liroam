# 拉卡拉聚合收单与多通道路由运维手册

本手册供值班研发与运营排障、证书轮换、通道应急回切与财务日对账使用。通用告警分级与处置见 `../ops-runbook.md`。

> **安全红线**：仓库、日志与工单严禁粘贴真实商户私钥（PEM）、真实商户号、终端号、开放平台 `AppID` 或证书序列号。本机开发密钥仅存放在仓外 `~/.config/liroam-secrets/lakala/` 与未入库的 `.env`，生产环境仅经后台加密保存（`lr_payment_channel_config.secret_cipher`，AES-GCM 密钥轮换同 `DATA_KEY_STALE` 规程）或密钥管理系统注入。

---

## 1. 架构与核心保障机制

1. **前台支付方式与底层收单通道完全解耦**：
   - 前台买家仅感知支付方式（`WECHAT` 微信支付、`ALIPAY` 支付宝、`UNIONPAY` 云闪付、`WALLET` 余额），任何 C 端页面与买家接口响应均不暴露底层收单机构名称。
   - 后台「**设置 › 系统设置 › 支付通道与路由**」（菜单 ID `9100000000000000250`）集中管控四条底层通道：`LAKALA`（拉卡拉开放平台 V3 聚合收单）、`WECHAT_DIRECT`（微信官方直连）、`ALIPAY_DIRECT`（支付宝官方直连）、`MOCK`（仅 `dev`/`test` 装配，`@Simulated` 生产门禁强制阻断）。
2. **终端合规硬拦截**：
   - `WECHAT_MP`（微信小程序）在接口层强制禁止启用 `ALIPAY` 与 `UNIONPAY` 路由，防止小程序审核驳回或违规封禁。
3. **在途订单与 100% 原路退款通道锁定**：
   - 每次拉起支付生成独立尝试单 `lr_payment_attempt`（单号 `PA...`），当场锁定当时的 `channel_code`、`merchant_no`、`term_no`、`sub_appid`。
   - 即使运营事后将路由切回微信/支付宝官方直连，切换前的在途订单回调、主动查单及所有历史已付订单的售后退款（`lr_payment_refund_attempt`），均严格按原胜出尝试单锁定的通道、商户号、终端号及 14 位对账流水号（`channel_log_no`）原路退回，绝不串通道。

---

## 2. 通道凭证配置、网关证书轮换与连通性探针自检

### 2.1 环境变量基线（可选默认值）
未在后台数据库覆盖前，`LAKALA` 通道支持从进程环境变量读取初始非空默认值：

| 环境变量名 | Spring 属性名 | 说明（示例均为脱敏占位符） |
| :--- | :--- | :--- |
| `LIROAM_LAKALA_BASE_URL` | `liroam.lakala.base-url` | 生产 `https://s2.lakala.com`；沙箱 `https://test.wsmsd.cn/sit` |
| `LIROAM_LAKALA_APP_ID` | `liroam.lakala.app-id` | 开放平台应用 ID（如 `<YOUR_LAKALA_APP_ID>`） |
| `LIROAM_LAKALA_SERIAL_NO` | `liroam.lakala.serial-no` | 商户签名证书序列号（如 `<YOUR_CERT_SERIAL_NO>`） |
| `LIROAM_LAKALA_MERCHANT_NO` | `liroam.lakala.merchant-no` | 15 位银联商户号（如 `822000000000000`） |
| `LIROAM_LAKALA_TERM_NO` | `liroam.lakala.term-no` | 8 位业务终端号（如 `T0000000`） |
| `LIROAM_LAKALA_SUB_APP_ID` | `liroam.lakala.sub-app-id` | 已绑定特约商户的微信公众号/小程序 `AppID`（未绑定时留空） |
| `LIROAM_LAKALA_PRIVATE_KEY_PATH` | `liroam.lakala.private-key-path` | 商户 RSA 私钥本地文件路径（PKCS#8 或 PKCS#1 PEM） |
| `LIROAM_LAKALA_CERT_PATHS` | `liroam.lakala.cert-paths` | 拉卡拉网关验签公钥 `.cer` 路径，多张证书用英文逗号分隔 |

### 2.2 零扣款连通性探针（`POST /manager/liroam/payment-routing/channels/LAKALA/probe`）
点击后台通道卡片上的「**连通性与验签自检**」按钮时，后端用不存在的探针单号 `PROBE_<毫秒时间戳>` 调用拉卡拉 `/api/v3/labs/trans/tradequery`（零资金变动）：
- **返回 `ready: true`（常见码 `BBS11105` 原交易不存在 / `000000`）**：证明商户私钥 `LKLAPI-SHA256withRSA` 请求签名正确、服务器出口 IP 白名单已放行、且本地网关 `.cer` 公钥证书对网关响应验签通过，可安全切入路由。
- **返回 `SIGNATURE_INVALID`**：网关 `.cer` 验签失败，核对是否漏传最新网关根/中级/应用公钥证书（`gatewayCertPems` 支持同时粘贴多段 `-----BEGIN CERTIFICATE-----` 平滑过渡轮换）。
- **网关报签名错误 / 证书序列号不匹配**：核对 `appId`、`serialNo` 与 `privateKeyPem` 是否来自同一套开放平台证书。
- **网关报 IP 未授权 / 连接超时**：确认生产出口公网固定 IP 已在拉卡拉开放平台加白名单。

### 2.3 网关 `.cer` 验签证书平滑轮换步骤
1. 从拉卡拉开放平台下载新网关验签 `.cer` 证书文本。
2. 在后台「支付通道与路由 › 拉卡拉聚合收单」编辑弹窗中，将**旧证书 PEM 与新证书 PEM 上下拼接**粘贴入 `gatewayCertPems` 保存（验签器按证书列表逐张尝试，命中任一合法签名即通过）。
3. 点击「连通性与验签自检」确认 `ready: true`。
4. 待网关侧完全切流至新证书且观察 24 小时无回调 `401` 验签告警后，再移除过期旧证书。

---

## 3. 应急通道切换SOP（拉卡拉 ↔ 微信/支付宝官方直连）

当某收单通道出现区域性抖动或维护窗口时：
1. 进入「**设置 › 系统设置 › 支付通道与路由**」。
2. 确认备用通道（如 `WECHAT_DIRECT` / `ALIPAY_DIRECT`）状态为 `已启用` 且点击「自检」显示 `已就绪`（未配置齐全的通道会被接口层 `400` 防呆拦截，无法误切）。
3. 在下方「`终端 × 支付方式` 路由矩阵」中，将受影响单元格切换至备用通道（或临时关闭云闪付），点击「保存路由」。
4. **秒级热生效核验**：
   - 审计表 `lr_audit_log` 立即记录 `PAYMENT_ROUTE_SWITCH`。
   - 新进入收银台的订单立即按新通道发单。
   - 切换前已拉起二维码/半屏收银台的在途单仍由原通道回调 `/buyer/payment/cashierCallback/notify/LAKALA` 或超时查单兜底完成入账。

---

## 4. 微信小程序收单模式切换与虚拟发货上报

1. **未绑定商户 `sub_appid` 阶段（半屏收银台模式）**：
   - `LAKALA` 通道配置中的 `subAppId` 留空时，小程序端发起 `WECHAT` 支付会自动走拉卡拉聚合收银台 `/api/v3/ccss/counter/order/special_create`，向前端返回 `action = "mp_embedded"`（`appId = "wx889424d565967811"` + `path`），前端直接调 `wx.openEmbeddedMiniProgram` 拉起半屏付款。
2. **完成 AppID 关联后切换原生 `wx.requestPayment`**：
   - 在拉卡拉商户控台完成自有小程序 `AppID` 与商户号绑定后，只需在后台 `LAKALA` 通道配置填入 `subAppId`，无需发版改代码，新交易且携带买家 `openId` 时即自动切换为 `/api/v3/labs/trans/preorder`（`trans_type = "71"`），返回 `action = "mp_pay"` 原生五要素。
3. **微信小程序订单发货管理（`upload_shipping_info`）**：
   - 拉卡拉回调/查单成功时，`lr_payment_attempt` 自动持久化 `acc_trade_no`（微信侧真实 28 位交易单号，如 `420000...`）。
   - 订单履约交码触发 `WechatMPServiceImpl.uploadShippingInfo` 时，桥接层自动以 `order_number_type = 2` + `transaction_id = acc_trade_no` 上报微信虚拟商品发货（`logistics_type = 3`），不依赖微信直连商户号 `mchId`。若发现某单未同步，可在后台查该单 `lr_payment_attempt.acc_trade_no` 是否非空并重推。

---

## 5. 异常场景排障与财务日对账

### 5.1 买家反馈「已扣款但订单仍显示待支付」
1. 买家在结果页刷新或等待 3 秒：收银台状态轮询接口 `GET /buyer/payment/cashier/attempt/{attemptNo}/status` 内置 ≥3 秒节流主动查单，若异步回调被公网抖动延迟，主动查单拿到 `SUCCESS` 会当场入账并发码。
2. 若买家已关闭页面：壳取消超时未付订单定时任务（`CancelOrderTaskExecute`）在关单前会先遍历该单全部 `lr_payment_attempt` 向原通道执行最终查单——若远端实付成功会自动补单入账、绝不误取消；确认全部未付才逐笔调网关 `close` 关单。
3. 值班人工核查：按商城订单号 `sn` 查 `SELECT attempt_no, channel_code, status, channel_trade_no, channel_log_no, acc_trade_no, fail_reason FROM lr_payment_attempt WHERE sn = ? OR li_order_sn = ?`。同时排查反向代理是否误拦截或改写了 `POST /buyer/payment/cashierCallback/notify/LAKALA` 的原始请求体或 `Authorization` 头。

### 5.2 买家并发双付 / 迟到付款
- 同一订单若产生两笔不同尝试单实付成功：首笔到达者锁定 `is_settled_order_winner = 1` 并完成订单入账；后到达的第二笔自动走其自身通道发起全额原路退回，尝试单置为 `DUPLICATE_REFUNDED`。
- 若订单已取消后才收到实付通知，系统同样自动触发原路全额退回并记审计 `PAYMENT_LATE_REFUND_FAILED`（若自动退回异常则人工介入按 `REFUND_FAILED` 规程核退）。

### 5.3 原路退款失败（告警 `REFUND_FAILED`）
- 按 `../ops-runbook.md` 中 `` `REFUND_FAILED` `` 条目处置：先核对 `lr_payment_refund_attempt` 的 `channel_code`、`origin_log_no`、`fail_reason`，登录对应收单控台核实是否已退，消除原因（如结算账户备付金不足）后在后台「退款单」点击重试原路退款，或线下退妥后标记确认已退。

### 5.4 财务日对账（`POST /manager/liroam/recon/payment`）
1. 进入「**财务 › 对账 › 日对账**」，选择账单日期与通道（`LAKALA` / `WECHAT_DIRECT` / `ALIPAY_DIRECT`）。
2. 上传拉卡拉商户控台导出的 CSV 账单：解析器自动兼容表头（`商户订单号/商户请求流水号`、`拉卡拉流水号/对账流水号` 14 位 `log_no`、`交易金额`、`交易类型` 过滤退款行），并通过 `lr_payment_attempt` 将尝试单号 `PA...` 或 14 位流水号反查回商城订单号 `li_order.sn`，仅与当日 `LAKALA` 通道入账订单逐笔比对长短款与金额差异。
