# 运维手册（值班用）

拿到告警先查本页对应条目；处置写进工单 / 值班群并在后台留处理说明。告警码与处置条目由 `RunbookCoverageTest` 保证一一对应（新加告警码不写本页，构建失败）。上线前核对项见 `launch-checklist.md`。

## 值班与分级

| 级别 | 含义 | 响应 |
|------|------|------|
| 严重（`CRITICAL`） | 买家已付款拿不到卡 / 敏感数据解不开 / 库满 / 告警本身失灵 | 立即处理；30 分钟内无进展升级给负责人 |
| 注意（`WARN`） | 积压、滞后、对账未做、阈值逼近 | 当班内处理；跨班交接写明 |

- 看哪里：后台首页「运营看板」（同「统计 › 运营看板」）看待交码、人工待办、告警条数，有「经营毛利」授权的角色另见今日订单行 / 实付 / 毛利与近 7 / 14 / 30 日趋势，点格子进对应明细；页面每 60 秒自动刷新（切到别的标签页暂停，头部开关可关）；「运维 › 运营告警」看当前快照；「运维概览」看库容量、各类积压、数据密钥版本。
- 推送：worker 进程（只在 manager-api，`LIROAM_WORKER_ENABLED=true`）每 5 分钟把每条告警写一行 WARN 日志 `运维告警[级别][编码] 标题 ×数量：说明`。日志平台按关键字 `运维告警[` 配推送，`[CRITICAL]` 走电话 / 加急，`[WARN]` 走群消息。值班通道（群、电话、轮值表）【待用户提供】。
- 阈值：全部是设置项 `alert.*`（`lr_setting`，后台改即生效），默认值见下表各条；上线后按业务量复核。

## 告警处置

### `ALERT_SOURCE_FAILED` 告警检查失败（严重）
某个告警来源查询异常，等于这块监控失明。看 manager-api 日志里同时间的异常栈（多为库连不上、表锁、SQL 超时）；库正常后下一轮巡检自动消失。持续出现按「数据库」排查。

### `COMMAND_MANUAL` 供应商指令转人工（严重）
重试用尽或结果不明（写后超时）的开卡 / 加包 / 停复机指令已转「卡与履约 › 人工待办」。先在供应商后台查该卡真实状态，再在人工待办按实际结果处理（已开通 → 标成功；未开通 → 重新发起或退款）。批量出现按「供应商故障」处置。

### `COMMAND_RETRYING` 供应商指令反复失败（注意，`alert.command_retry_attempts` 默认 3 次）
指令仍在自动重试。少量：观察；同一供应商大量：按「供应商故障」处置。

### `RATE_LIMITED` 供应商限流频繁（注意，`alert.rate_limited_per_hour` 默认 20 次/时）
本地令牌桶在推迟指令，买家交付会变慢。确认供应商给的 QPS 是否下调；大促前与供应商申请提额。

### `MANUAL_BACKLOG` 人工待办积压（注意，`alert.manual_backlog` 默认 20 条 / `alert.manual_task_age` 24 小时）
「人工待办」按创建时间从早到晚处理；超龄的优先。积压原因集中在某一类时找对应条目。

### `CREDENTIAL_TIMEOUT` 卡开通后长时间未交码（严重）
买家已付款但没拿到激活码 / 物流。在「卡台账」找到该卡：池卡 / 导入交码的补录交码内容，实体卡录物流；供应商侧未出码则联系供应商，必要时退款。

### `POLL_LAG` 用量查询滞后（注意，`alert.poll_lag` 默认 30 分钟）
worker 没跟上或供应商查询接口慢。看 manager-api 是否存活、worker 日志有无异常、是否同时有 `RATE_LIMITED`；只影响用量展示，不影响交付。

### `SHELL_DELIVERY_FAILING` 壳订单发货回写失败（注意，`alert.shell_delivery_attempts` 默认 3 次）
卡已交付但商城订单没置为已发货，买家端订单状态不对。看 manager-api 日志中壳发货异常（订单状态被改、物流公司未启用等），修正后等补偿任务重试；仍失败在商城后台手工发货。

### `FX_STALE` 汇率过期（注意）
汇率同步失败超过设置时长。「定价 › 定价与汇率」看来源与最近同步；手工同步一次，来源故障时暂停调价确认。

### `REPRICE_PENDING` 调价建议待确认（注意）
汇率或资费变动后出了新建议。在「定价 › 调价」逐条确认或驳回。

### `REPRICE_BACKLOG` 调价建议积压（注意，`alert.reprice_pending_age` 默认 24 小时）
同上，已超时未处理，售价可能低于成本，优先看毛利率最低的。

### `AGENT_NEGATIVE_BALANCE` 代理佣金余额为负（注意）
已提现后发生退款冲正，后续佣金会先抵扣。金额大或长期不回正时联系该分销员线下追回，结果记在「佣金与提现」。

### `WITHDRAWAL_BACKLOG` 提现申请积压（注意）
「佣金 › 佣金与提现」审批或登记打款。

### `REFUND_FAILED` 原路退款失败待人工（严重）
「旅行卡 › 退款」状态选「退款中」，看「原路退款失败原因」（同一条在人工待办 `REFUND_FAILED`）。先到该订单的支付平台（微信 / 支付宝商户后台，余额支付看会员余额明细）查这笔钱实际有没有退出：
- 没退出且原因可消除（渠道临时故障、余额锁冲突）→「重试原路退款」。
- 已退出（壳提交成功但本地事务回滚、渠道回调丢失）或无法原路退（微信 `ABNORMAL` 账户异常、无订单实付快照、未接商城支付）→ 在支付平台手工退款（已退出的跳过这步），再「确认已退」。卡收尾与佣金冲正随之执行，审计记 `REFUND_COMPLETE_MANUAL`。
不确定时不要重试，避免重复退款。

### `REFUND_PENDING_STALE` 原路退款迟迟未到账（注意，`refund.alert_pending_age` 默认 24 小时）
多为微信退款等回调。到微信商户后台按商户退款单号（壳 `li_refund_log.out_order_no`）查：成功则核对回调地址可达后等下一次回调或联系开发补记；失败按 `REFUND_FAILED` 处理。

### `PAYMENT_RECON_MISSING` 昨日支付对账未做（注意）
在「财务 › 日对账」按通道（`LAKALA` / `WECHAT_DIRECT` / `ALIPAY_DIRECT`）导入昨日支付渠道账单（直连标准 CSV 列 `order_sn,trade_no,amount`，拉卡拉支持控台导出中文表头 CSV 自动按尝试单号/14 位流水号反查商城订单号，详见 `runbooks/lakala-payment.md`）。

### `RECON_DIFF_OPEN` 对账差异待处理（注意）
「日对账」逐条看差异（支付 / 供应商 / 渠道），查明后标已处理或忽略并写原因。

### `DB_CAPACITY` 数据库占用接近容量（≥80% 注意，≥100% 严重；`alert.db_capacity_mb` 默认 20480 MB，设 0 不检查）
「运维概览」看最大的表。先确认是否异常增长（日志表、重复导入）；再扩容磁盘 / 实例或归档历史数据。扩容后同步检查备份存储空间。阈值按实例实际配额改。

### `DATA_KEY_UNREADABLE` 敏感数据解不开（严重）
库里有行的 `key_version` 在当前进程没有对应密钥 `LIROAM_DATA_KEY_Vn`（告警说明里写了缺哪个版本）。多为下线旧密钥前没重加密完，或新进程漏配密钥。立刻把该版本密钥补回密钥管理并重启后端；不要再写入。见「数据密钥轮换」。

### `DATA_KEY_STALE` 敏感数据仍用旧密钥版本（注意）
轮换后还有旧版本数据。在「运维概览 › 数据密钥」分批「重加密一批」直到待重加密为 0，再按流程下线旧版本。

## 积压一览（「运维概览」）

| 编码 | 含义 | 去哪处理 |
|------|------|----------|
| `PENDING_CREDENTIAL` | 已开通、还没交付给买家的卡（含等实名的；首页看板「待交码」） | 卡与履约 › 卡台账按状态筛；超时的同 `CREDENTIAL_TIMEOUT` |
| `SUPPLIER_COMMANDS` | 未完成的供应商指令 | 正常在流转；持续增长按「供应商故障」 |
| `MANUAL_TASKS` | 未处理人工待办 | 卡与履约 › 人工待办 |
| `SHELL_DELIVERIES` | 待回写商城发货 | 见 `SHELL_DELIVERY_FAILING` |
| `CHANNEL_WRITEBACKS` | 回传失败或转人工的渠道单 | 渠道 › 渠道订单（转人工的按渠道后台实际状态处理） |
| `RECON_DIFFS` | 未处理的对账差异 | 财务 › 日对账 |

## 场景手册

### 供应商故障
1. 判断范围：告警 `COMMAND_RETRYING` / `COMMAND_MANUAL` / `RATE_LIMITED` 是否集中在同一供应商；「运维概览」`SUPPLIER_COMMANDS` 是否持续增长。
2. 联系供应商确认故障与预计恢复时间；期间指令自动退避重试，不需要手工重发。
3. 长时间不可用：在「旅行卡上架」页「SKU 绑定」下架该供应商的 SKU，避免继续收单。
4. 恢复后：积压指令自动消化；`COMMAND_MANUAL` 转人工的逐条按供应商后台实际状态处理；已付款超时未交付的主动联系买家或退款。
5. 演练（本机）：`POST /manager/liroam/dev/mock-upstream/faults` `{"adapterKey":"mock-shape-a","operation":"PROVISION","failure":"CONNECT_FAILED","count":5}` 让模拟供应商接下来 5 次开卡失败；买一张该供应商的卡观察告警与恢复；`/faults/clear` 清除。只在 dev/test 装配。

### 数据库备份与恢复
- 生产：全量备份 + binlog 增量，保留期与存放位置【待用户提供】；上线前在隔离库做一次恢复演练（上线清单 #13）。
- 本机：`node scripts/dev.mjs backup` 写 `temp/backups/lilishop-<UTC时间>.sql.gz`；`node scripts/dev.mjs restore-drill` 恢复到临时库 `lilishop_restore_drill`，逐表行数与触发器数比对后删除临时库，输出用时。
- 真恢复（数据被写坏时）见下节「数据回滚」；只是新版本有问题时用「应用版本回滚」，不动库。

### 应用版本回滚（不回滚库，上线清单 #14）
迁移只增不改（`AdditiveMigrationsTest`），上一版应用直接跑在新库上。
1. 备份一次：`node scripts/dev.mjs backup`（生产按备份规程补一次全量）。
2. 准备上一版制品。生产：上一版镜像。本机：`git worktree add --detach <目录> <上一版 commit>`，在该目录 `mvn -B -q -pl shop/lilishop/manager-api,shop/lilishop/buyer-api -am package -DskipTests`（JDK 21，约 30 秒）。
3. 停后端：`node scripts/dev.mjs stop-backends`（只停两个 API，前端与容器不动）。manager-api 优雅停机约 35 秒，端口 1 秒就放掉，其间 worker 仍会写库；命令等到进程退出才返回，生产同样要等旧进程退出。
4. 起上一版：本机 `node scripts/dev.mjs up --ui=none --backend-from=<目录>`；生产换回上一版镜像滚动重启。旧版启动日志里 Flyway 的 WARN `Schema ... has a version (...) that is newer than the latest available migration` 是预期（新版迁移已在库里），不是故障；出现 `Validate failed` 才是迁移不兼容，立即停下评审。
5. 复核：`node scripts/dev.mjs health` 全 PASS；「运营告警」没有新增严重项；「运维概览」无「无法解密」行；走一单确认出卡（本机用模拟渠道造单 → 立即拉单）。
6. 修好后回到新版：`stop-backends` → `up --ui=none`（本机仓根的 jar 须是 main 构建的，不确定就加 `--build`）。

### 数据回滚（恢复到备份时点）
只在数据被写坏（误操作、错误迁移）时用。备份时点之后本库的写入全部丢失，第 4 步必须做。
1. 停后端：`node scripts/dev.mjs stop-backends`。
2. 恢复。生产：恢复到新库并核对 → 改连接指向新库。本机连接库名固定为 `lilishop`，改为原库重建：`node scripts/dev.mjs restore <备份文件> --yes`——先自动备份当前库（回滚的回滚，也是第 4 步的依据），再整库重建（`utf8mb4_unicode_ci`），最后按 `restore-drill` 口径逐表核对行数与触发器。
3. 起后端：`node scripts/dev.mjs up --ui=none`，按上节第 5 步复核。
4. 补齐丢失的外部事实：用「恢复前自动备份」跑一次 `restore-drill <该文件>`，差异列表就是丢掉的表与行数。重点是外部已经发生、本库已不记得的事：渠道已付款订单（真实渠道按时间窗重新拉单；本机模拟渠道的订单在 JVM 内存里，重启即丢）、供应商侧已开的卡（对供应商卡列表，防止重复开卡或卡丢失）、支付回调（「日对账」导入账单）、买家注册与下单。
5. Redis 不随库回滚（登录态保留）。回滚窗口内改过系统设置或商品时，清对应缓存（本机 `demo` 清商品缓存用的是 `*GOODS*` 模式）。

### 数据密钥轮换（敏感字段 AES-GCM，`LIROAM_DATA_KEY_V1..V32`）
新写入用最大版本，旧版本只解密；查重 HMAC 密钥 `LIROAM_DATA_HASH_KEY` 不轮换。加密列登记在 `liroam-schema` 的 `SealedTables`（新加 `*_cipher` 列不登记测试失败）。
1. 新增：在密钥管理加 `LIROAM_DATA_KEY_V(n+1)`（32 字节随机，base64），滚动重启全部后端。本机：`node scripts/dev.mjs rotate-data-key` 再 `up --ui=none`。
2. 重加密：「运维概览 › 数据密钥」点「重加密一批」（每批 1–1000 行，乐观更新，可重复、可中断），直到待重加密为 0；出现 `DATA_KEY_STALE` 即未完成。
3. 下线旧版本：确认所有表都没有该版本的行后，从密钥管理删除旧版本并重启。本机：`node scripts/dev.mjs retire-data-key <n>`（有剩余行或是当前版本会拒绝）。
4. 复核：「运维概览」无「无法解密」行；买家「我的卡」能看到激活码。出现 `DATA_KEY_UNREADABLE` 按该条处置。
- 密钥泄露：同上流程立即执行，重加密完成前不下线；同时排查泄露途径。生产密钥管理系统与审批流程【待用户提供】。

### 新买家站切换（本机演练 / 生产，上线清单 #27a、#32a）

买家入口从 Lilishop PC 端（`shop/lilishop-ui/buyer`）切到 Nuxt 新站（`apps/buyer-web`）。老端代码保留，生产停部署新买家站制品即可。

**本机**
1. 起栈：`node scripts/dev.mjs up`（默认起 buyer-web；若只要老买家 PC 用 `--ui=manager,seller,buyer`）。
2. 演示目录：`node scripts/dev.mjs demo`（含区域组 ASIA2/WORLD 与多国在售套餐，使 `/esim/JP` 的 regionPlans 非空）；`node scripts/dev.mjs health` 须 buyer-web 200 且 API 指向 buyer-api。
3. 地址：切换演练时把管理端 `BASE_SETTING.staticPageAddress` 与 `CONNECT_SETTING.pc` 从老 PC 端口改为 `deploy/ports.env` 里的新站 URL（本机 `http://localhost:39010`），使支付宝 PC 回跳 `/payDone` 落在新站；`dev-seed.sql` 仅在空值时写入老 PC 地址，运营改过后不会自动覆盖。
4. 验收：手机与 PC 浏览器走「目的地 → 套餐 → 支付 → 我的卡」；API 层可先用演示 SKU 深链 `checkout?skuId=…` 验 BUY_NOW + 余额（新会员须先充值）。步骤表见 Project store `docs/ws14-local-switch-drill.md`。
5. 回退：`staticPageAddress` / `CONNECT_SETTING.pc` 改回老 PC 地址 → `up --ui=buyer`；不动库。

**生产**
1. DNS / 反代：新站域名 + `buyer-api` 公网；`NUXT_SITE_URL`、`NUXT_PUBLIC_BUYER_API_URL` 与壳 `BASE_SETTING` / 支付回调一致（`launch-checklist.md` #27、#27a、#32、#32a）。
2. 去掉余额支付（#34）、老买家端停部署；功能开关与首页装修按 WS2 保持关闭入口。
3. 切换后走一单真/沙箱支付并看交码与 `我的卡`；异常时按「应用版本回滚」回上一版前端部署，地址指回老 PC（若仍保留）。

### 新渠道接入
渠道只经 `ChannelAdapter`（拉单 / 回传 / 日对账单）接入，业务代码不改：
1. 新模块 `modules/liroam-channel-<名字>`：实现适配器，bean 名 = `lr_channel.adapter_key`；渠道名只许出现在本模块（`VendorNameScanTest` 登记名字）；面向用户的文案迁移（如关于我们正文）点名渠道时，逐文件登记在该测试的 `USER_COPY_FILES` 并写理由。
2. 本机先做模拟实现：继承 `liroam-channel-mock` 的 `SimulatedChannel`，只写该渠道报文形状；后台「渠道订单」的模拟面板自动出现，可造单 / 改对账 / 注入回传失败。
3. 后台「渠道与 SKU 映射」加渠道与映射；走通 拉单 → 出卡 → 回传 → 买家认领到「我的卡」 → 日对账。
4. 真适配器拿到资质、密钥、报文样例后替换，`adapter_key` 切过去即可。现有：京东 `mock-jd`、小红书 `mock-xhs`（均只模拟，真实字段【待核实】）。

### 日常迭代、单组件发版、Flyway 增量数据库迁移与支付密钥替换 SOP

#### 1. 单组件镜像打包与 ACR 推送（开发机执行）
生产环境采用阿里云杭州 ACR 单仓库 `registry.cn-hangzhou.aliyuncs.com/qing358/liroam`，以 `<component>-<version>` Tag 区分各服务（`buyer-web`、`buyer-api`、`manager-api`、`manager-ui`）。日常迭代只需构建并推送发生变更的组件，无需全量重打 4 个镜像：

```bash
# 示例 A：仅修改了新买家站前端 apps/buyer-web，发版 v0.1.1
node scripts/docker-release.mjs release --version=v0.1.1 --components=buyer-web

# 示例 B：修改了后端公共模块或数据库迁移，同时打包推送 buyer-api 与 manager-api
node scripts/docker-release.mjs release --version=v0.1.1 --components=buyer-api,manager-api

# 示例 C：仅在本地预览即将执行的构建与推送计划（不实际执行）
node scripts/docker-release.mjs release --version=v0.1.1 --components=buyer-web --dry-run
```

> 说明：`scripts/docker-release.mjs` 会先在本机编译对应前端/后端产物，再调用轻量运行时 Dockerfile 封装镜像并推送至 ACR。

#### 2. 生产机单容器热更新（生产机 `/www/liroam` 执行）
`deploy/compose.prod.yaml` 为 4 个服务分别提供了独立版本变量（默认回退到 `LIROAM_IMAGE_VERSION`）：
- `LIROAM_BUYER_WEB_VERSION`（对应 `buyer-web`，宿主机 `127.0.0.1:39010`）
- `LIROAM_BUYER_API_VERSION`（对应 `buyer-api`，宿主机 `127.0.0.1:39888`）
- `LIROAM_MANAGER_API_VERSION`（对应 `manager-api`，宿主机 `127.0.0.1:39887`）
- `LIROAM_MANAGER_UI_VERSION`（对应 `manager-ui`，宿主机 `127.0.0.1:39003`）

在生产机 `/www/liroam` 下执行单容器升级步骤：
```bash
cd /www/liroam
# 1) 更新 /www/liroam/.env.prod 中对应组件的版本号（例如仅升级 buyer-web 到 v0.1.1）
sed -i 's/^LIROAM_BUYER_WEB_VERSION=.*/LIROAM_BUYER_WEB_VERSION=v0.1.1/' .env.prod

# 2) 拉取新镜像并仅重建该容器（其余 3 个容器零中断）
docker compose --env-file .env.prod -f compose.prod.yaml pull buyer-web
docker compose --env-file .env.prod -f compose.prod.yaml up -d --no-deps buyer-web
```

#### 3. Flyway 增量数据库迁移规程（严禁再次全库导入导出）
生产库（青岛 RDS `lilishop`）已完成基线初始化并由 `lr_flyway_schema_history` 接管版本控制：
1. **后续一切表结构、索引、系统配置与菜单变更**，一律在 `modules/liroam-schema/src/main/resources/db/migration/liroam/` 下新增增量迁移脚本：
   - 版本化迁移：`V<YYYYMMDDHHmm>__<模块与简述>.sql`（只增不改，受 `AdditiveMigrationsTest` 门禁保护，已入库执行的 `V*.sql` 严禁修改内容以免破坏 checksum）。
   - 可重复迁移：`R__liroam_menu.sql`、`R__liroam_shell_features.sql`（内容变更时 Flyway 自动按新 checksum 重跑）。
2. **自动增量生效**：当包含新迁移脚本的 `manager-api` / `buyer-api` 镜像在生产机启动时，Spring Boot 内置 Flyway 会自动核对 `lr_flyway_schema_history` 并仅顺序执行新增的增量 SQL，**严禁在日常迭代中对生产 RDS 执行全库 `mysqldump` 覆盖导入**。
3. **发版顺序**：涉及数据库迁移的迭代，在生产机先升级 `manager-api`（`docker compose --env-file .env.prod -f compose.prod.yaml up -d --no-deps manager-api`），观察 `docker logs -f liroam-manager-api-1` 确认 `Successfully applied N migration(s)` 且启动成功后，再升级 `buyer-api` 与前端容器。

#### 4. 生产机支付证书与密钥目录（`/www/liroam/certs/`）及正式材料平滑切换步骤
生产机已统一建立宿主机证书目录 `/www/liroam/certs/`（目录权限 `0700`，证书文件权限 `0600`），并通过 `compose.prod.yaml` 只读挂载进 `manager-api` 与 `buyer-api` 容器内相同路径 `/www/liroam/certs:ro`：
- **拉卡拉证书目录** `/www/liroam/certs/lakala/`：
  - `api_private_key.pem`（商户 RSA 私钥）
  - `api_cert.cer` / `api_public_key.pem`（商户公钥证书）
  - `lkl-apigw-v1.cer`、`lkl-apigw-v2.cer`（拉卡拉网关验签公钥证书）
- **支付宝证书目录** `/www/liroam/certs/alipay/`：
  - `app_public_cert_<appId>.crt`（应用公钥证书）
  - `alipay_public_cert_production.crt`（支付宝公钥证书）
  - `alipay_root_cert_production.crt`（支付宝根证书）
- **微信支付证书目录** `/www/liroam/certs/wechat/`（预留宿主机证书目录；微信直连 V3 私钥与公钥亦可直接在后台 `WECHAT_PAYMENT` 配置）。

**正式支付资质下发后的平滑切换步骤**：
1. **上传正式证书文件**：将正式证书上传至生产机 `/www/liroam/certs/lakala/` 或 `/www/liroam/certs/alipay/`，执行 `chmod 600 /www/liroam/certs/*/*`（因容器已挂载 `/www/liroam/certs:/www/liroam/certs:ro`，容器内立即可见，无需重打镜像）。
2. **更新环境变量或后台配置**：
   - **拉卡拉（`LAKALA`）**：修改 `/www/liroam/.env.prod` 中的 `LIROAM_LAKALA_APP_ID`、`LIROAM_LAKALA_SERIAL_NO`、`LIROAM_LAKALA_MERCHANT_NO`、`LIROAM_LAKALA_TERM_NO`、`LIROAM_LAKALA_SUB_APP_ID`（或在运营后台 `https://admin.mymanyou.com`「设置 › 系统设置 › 支付通道与路由 › 拉卡拉聚合收单」直接填入新商户号、序列号、私钥 PEM 与网关公钥证书保存，后台保存后加密落库 `lr_payment_channel_config` 立即生效），点击「连通性与验签自检」确认 `ready: true`。
   - **支付宝直连（`ALIPAY_DIRECT`）与微信直连（`WECHAT_DIRECT`）**：在运营后台「设置 › 系统设置 › 支付设置」更新 `appId`、`mchId`、`serialNumber`、`apiKey3`、`privateKey` 及容器内证书路径 `/www/liroam/certs/alipay/...`（确认 `callbackUrl` 为 `https://api.mymanyou.com`）；若修改了 `/www/liroam/.env.prod` 中的 `LIROAM_WECHAT_MP_APP_ID` / `LIROAM_WECHAT_MP_APP_SECRET`，执行 `docker compose --env-file .env.prod -f compose.prod.yaml up -d manager-api buyer-api` 重建后端容器即可。
   - **清理设置缓存**：若直接通过 SQL 更新了 `li_setting`，执行 `docker exec redis_tllk-redis_tLLK-1 redis-cli -a "$LIROAM_REDIS_PASSWORD" DEL "{setting}::ALIPAY_PAYMENT" "{setting}::WECHAT_PAYMENT" "{setting}::PAYMENT_SUPPORT"` 立即刷新缓存。

## 演练记录

| 日期 | 环境 | 演练 | 结果 | 用时 / 备注 |
|------|------|------|------|-------------|
| 2026-11-23 | 本机 dev 栈（mock 供应商 / mock 渠道） | 供应商故障：`mock-shape-a` 开卡注入 3 次 `CONNECT_FAILED`，经 `mock-xhs` 渠道单触发 | 第 3 次失败后出 `COMMAND_RETRYING`、「运维概览」`SUPPLIER_COMMANDS`=1；第 4 次自动成功，告警自动消失；无人工介入 | 注入到开通约 4 分钟（退避 30s / 1m / 2m） |
| 2026-11-23 | 本机 dev 栈 | 备份与恢复：`backup` → `restore-drill` | 240 张表逐表行数一致，触发器 4 / 4；首轮有 2 张表差 1 行（备份后 worker / 访问日志写入），复跑一致 | 恢复 24.6 秒（备份约 1.1 MB） |
| 2026-11-23 | 本机 dev 栈 | 应用版本回滚：main `1cf377f2b` → `0a8e64dcd`（最新迁移 `V202611261330` 之前一版，验旧版跑新库）→ 回到 main；按「应用版本回滚」走 `backup` → `stop-backends` → `up --ui=none --backend-from=<旧版 worktree>` → 回 main | 旧版 Flyway 只打 WARN「库版本新于本地最新迁移」后正常启动；health 全 PASS；旧版上模拟渠道 `mock-xhs` 造单 → 拉单 → 出卡（`PROVISIONED`，密文用当前 V2）；告警只有既有的 `PAYMENT_RECON_MISSING` | 旧版构建 23 秒；停后端 37 秒（manager-api 优雅停机约 35 秒）；起后端 25 秒；每次切换 API 中断约 1 分钟 |
| 2026-11-23 | 本机 dev 栈 | 数据回滚：在旧版上写入一张渠道单与卡后 `stop-backends` → `restore <回滚前备份> --yes` → `up --ui=none`（main） | 自动先备份当前库；重建后逐表行数与触发器 4 / 4 一致；渠道单、卡、供应商指令等 10 张表的新写入全部回到备份时点；health 全 PASS；与演练开始时的备份比只差 `li_system_log` 3 行（复核时的后台登录日志） | 重建 23.8 秒 + 核对 26 秒，整条命令 61 秒 |
| 2026-11-23 | 本机 dev 栈 | 回滚演练发现并已修正 | ① 原预案无法只停后端（`down` 连前端和容器一起停），也没法起上一版 jar → 加 `stop-backends`、`up --backend-from`；② 停后端只等端口释放，端口 1 秒就放，manager-api 进程还活约 35 秒、worker 仍可写库 → 改为等进程退出；③「恢复到新库并改连接」在本机做不到（连接库名固定）→ 加 `restore` 原库重建并自动先备份；④ 临时恢复库默认 `utf8mb4_0900_ai_ci`，与源库 `utf8mb4_unicode_ci` 不一致 → 对齐；⑤ 数据回滚后备份时点之后的模拟渠道单不会被重新拉回（订单在模拟渠道的 JVM 内存里）→ 手册补「补齐丢失的外部事实」一步 | 第一轮手工演练、第二轮用修正后的命令复跑，结果一致 |
| 2026-11-23 | 本机 dev 栈（假密钥） | 数据密钥轮换：`rotate-data-key` → 重启 → 「运维概览」重加密 → `retire-data-key 1` → 重启 | 轮换后 5 张表 49 行待重加密并出 `DATA_KEY_STALE`；一批重加密完 0 行；下线 V2 被拒（当前版本）、下线 V1 通过；只剩 V2 时无法解密 0 行，买家「我的卡」激活码正常 | 约 3 分钟（含两次后端重启） |
| 2026-11-29 | 本机 dev 栈 main `1192d4cee` | 新买家站切换演练 WS14：`up --ui=buyer-web` + `demo` + `health`；核对 `BASE_SETTING.staticPageAddress`；API 深链 BUY_NOW + 余额；浏览器截图 | health 全 PASS；K3 `destinations` 未合入，首页搜目的地未走通；`staticPageAddress` 仍 `39000`；充值后余额支付与「我的卡」PASS；详见 store `docs/ws14-local-switch-drill.md`、`media/p9/ws14/` | buyer-web 启动约 18s；API 全链约 8s |
