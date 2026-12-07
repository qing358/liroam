<template>
  <div class="search lr-ops-manual">
    <el-card class="lr-header-card">
      <div class="lr-header-bar">
        <div>
          <h2 class="lr-page-title">轻游运营手册</h2>
          <p class="lr-page-subtitle">
            涵盖旅行卡配货上架顺序、港币成本与人民币售价汇率联动、实名与履约全链路状态、上游控台联动观测、退款与渠道分销支付周边机制及每日巡检清单，点击各环节按钮可直接跳转对应工作台。
          </p>
        </div>
        <div class="lr-header-actions">
          <el-button type="primary" plain @click="goRoute('liroamOpsDashboard')">运营看板</el-button>
          <el-button type="primary" plain @click="goRoute('liroamTravelCardListing', { tab: 'listing' })">旅行卡上架</el-button>
          <el-button type="primary" plain @click="goRoute('liroamCards')">卡台账</el-button>
          <el-button type="primary" plain @click="goRoute('liroamManualTasks')">人工待办</el-button>
        </div>
      </div>
    </el-card>

    <el-card>
      <el-tabs v-model="activeTab">
        <el-tab-pane label="一、套餐上架顺序" name="onboarding">
          <el-alert
            type="info"
            :closable="false"
            show-icon
            title="上架一个套餐的先后顺序：跟着下方 5 步从上传启用资费表、建套餐模板、绑套餐映射、走上架向导到同步空卡入池依次点击即可完成首单上架。"
            class="mb_10"
          />
          <el-steps :active="5" finish-status="success" simple class="lr-steps mb_10">
            <el-step title="1. 上传并启用上游资费表" />
            <el-step title="2. 核对或新建套餐模板" />
            <el-step title="3. 建立套餐映射" />
            <el-step title="4. 走旅行卡上架向导" />
            <el-step title="5. 同步上游空卡入池" />
          </el-steps>

          <div class="lr-step-cards mb_10">
            <el-card v-for="row in listingSteps" :key="row.no" shadow="never" class="lr-step-card">
              <div class="lr-step-head">
                <div class="lr-step-title-wrap">
                  <el-tag size="small" type="primary">第 {{ row.no }} 步</el-tag>
                  <span class="lr-step-title">{{ row.title }}</span>
                </div>
                <div class="lr-action-group">
                  <el-button
                    v-for="act in row.actions"
                    :key="act.label"
                    size="small"
                    type="primary"
                    plain
                    @click="goRoute(act.route, act.query)"
                  >
                    {{ act.label }}
                  </el-button>
                </div>
              </div>
              <el-descriptions :column="1" border size="small">
                <el-descriptions-item label="去哪点什么" label-class-name="lr-step-label">
                  {{ row.whereToClick }}
                </el-descriptions-item>
                <el-descriptions-item label="填哪几个关键项" label-class-name="lr-step-label">
                  {{ row.fields }}
                </el-descriptions-item>
                <el-descriptions-item label="怎么算配好" label-class-name="lr-step-label">
                  {{ row.doneCriteria }}
                </el-descriptions-item>
              </el-descriptions>
            </el-card>
          </div>

          <el-descriptions title="卡形态与上下游双码核心机制速查" :column="2" border>
            <el-descriptions-item label="三种卡形态说明">
              <el-tag size="small" type="primary" class="mr_10">eSIM / 实体卡 / 纯软卡</el-tag>
              eSIM 付款后扫码安装无需寄快递；实体 SIM 卡下单后由运营寄出并录入快递单号；纯软卡（Soft SIM）需资费表含软卡 Profile 卡费且区域支持方可绑定。
            </el-descriptions-item>
            <el-descriptions-item label="45407_D 与 45407 卡池兼容">
              <el-tag size="small" type="danger" class="mr_10">45407_D vs 45407</el-tag>
              45407_D 为纯数据卡池（纯流量套餐下单时 45407 与 45407_D 同形态空卡池自动双向兼容领卡）；售卖含语音或短信套餐须使用 45407 全功能卡池（对应资费表语音短信单价及每月 1.2 HKD 手机号码月租费）。
            </el-descriptions-item>
            <el-descriptions-item label="上游服务配置码（svcCode）">
              <el-tag size="small" type="primary" class="mr_10">支持在线新建</el-tag>
              控制卡片开启的 4G/5G 网络、语音、短信与 Area Group（地区群组）；在套餐映射弹窗可直接下拉选择或点击在线新建服务配置码一键生成，无需登录上游门户。
            </el-descriptions-item>
            <el-descriptions-item label="上游流量包（packCode）与多供应商隔离">
              <el-tag size="small" type="success" class="mr_10">高级参数在线新建</el-tag>
              系统采用多供应商隔离设计：在套餐映射弹窗可直接下拉选择或点击在线新建上游流量包（支持有效期模式、达量限速 FUP、APN 与多周期循环）；未对接远端目录的供应商自动切换为手动输入。
            </el-descriptions-item>
          </el-descriptions>
        </el-tab-pane>

        <el-tab-pane label="二、汇率与调价联动" name="fx">
          <el-alert
            type="info"
            :closable="false"
            show-icon
            title="汇率与周边配置是怎么联动的：上游按港币（HKD）结算拿货成本，前台商城按人民币（CNY）向买家收款；系统自动折算成本并监控毛利率，默认开启仅提醒 + 人工确认保护。"
            class="mb_10"
          />
          <el-descriptions title="汇率折算与售价保护机制" :column="2" border class="mb_10">
            <el-descriptions-item label="上游结算币种">
              <el-tag size="small" type="warning" class="mr_10">港币（HKD）</el-tag>
              套餐映射中录入的拿货单价为港币成本，对应上游月度采购账单。
            </el-descriptions-item>
            <el-descriptions-item label="前台售卖币种">
              <el-tag size="small" type="success" class="mr_10">人民币（CNY）</el-tag>
              买家在网页端与小程序看到并支付的价格统一为人民币。
            </el-descriptions-item>
            <el-descriptions-item label="默认调价模式">
              <el-tag size="small" type="primary" class="mr_10">仅提醒 + 人工确认</el-tag>
              汇率或上游资费变动超阈值时仅生成调价建议单，绝不自动乱改线上在售商品价格。
            </el-descriptions-item>
            <el-descriptions-item label="在途订单保护">
              <el-tag size="small" type="info" class="mr_10">已下单锁价</el-tag>
              买家一旦提交订单即锁定成交价、当时汇率与成本快照，后续调价不影响历史订单与分销佣金。
            </el-descriptions-item>
            <el-descriptions-item label="毛利计算公式" :span="2">
              人民币预估拿货成本 = 港币拿货价 × 当前生效 HKD 兑 CNY 汇率；预估毛利率 =（人民币售价 - 人民币预估拿货成本）÷ 人民币售价。
            </el-descriptions-item>
          </el-descriptions>

          <el-table :data="fxLinkageRows" border style="width: 100%">
            <el-table-column prop="module" label="联动模块" width="160" />
            <el-table-column prop="trigger" label="触发场景" width="220" />
            <el-table-column prop="behavior" label="系统自动计算与拦截行为" min-width="280" />
            <el-table-column prop="opsGuide" label="运营操作指引" min-width="240" />
            <el-table-column label="快捷入口" width="140" align="center" fixed="right">
              <template #default="{ row }">
                <el-button size="small" type="primary" plain @click="goRoute(row.route, row.query)">{{ row.btnLabel }}</el-button>
              </template>
            </el-table-column>
          </el-table>
        </el-tab-pane>

        <el-tab-pane label="三、买卡到用完与实名" name="journey">
          <el-alert
            type="info"
            :closable="false"
            show-icon
            title="用户从买卡到用完：涵盖三种实名门禁策略、新购首单、待实名拦截与核验放行、同卡加包续费、用量查询与异常兜底完整流转。"
            class="mb_10"
          />
          <el-descriptions title="三种实名门禁模式与号码卡开关规则" :column="2" border class="mb_10">
            <el-descriptions-item label="不要求实名（NONE）">
              <el-tag size="small" type="success" class="mr_10">付款即履约</el-tag>
              适用于日本、韩国、欧美等无需实名的纯数据区域，买家付款后立即调上游开卡并出码或进入待发货。
            </el-descriptions-item>
            <el-descriptions-item label="提示实名（PROMPT）">
              <el-tag size="small" type="primary" class="mr_10">出码并提示</el-tag>
              买家付款后正常出码，同时在订单详情与卡包显著提示买家按目的地规定完成实名登记。
            </el-descriptions-item>
            <el-descriptions-item label="实名后交付（BEFORE_DELIVERY）">
              <el-tag size="small" type="danger" class="mr_10">先审后开卡</el-tag>
              港澳台等法规要求区域必选；买家提交证件并经运营在卡台账点实名核验通过前，严禁出码、严禁调上游开卡、严禁发货。
            </el-descriptions-item>
            <el-descriptions-item label="含号码卡全局门禁">
              <el-tag size="small" type="warning" class="mr_10">号码卡开关</el-tag>
              含语音或短信真实号码的卡产品默认挂号码卡门禁；卡产品页顶部可一键切换号码卡全局可售开关，关闭时前台自动拦截下单。
            </el-descriptions-item>
          </el-descriptions>

          <el-table :data="journeyRows" border style="width: 100%">
            <el-table-column prop="stage" label="生命周期阶段" width="160" />
            <el-table-column prop="buyerSee" label="买家端操作与所见" min-width="220" />
            <el-table-column prop="systemDo" label="系统后台自动流转" min-width="250" />
            <el-table-column label="后台状态标识" width="150" align="center">
              <template #default="{ row }">
                <el-tag size="small" :type="row.tagType">{{ row.statusTag }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column prop="opsDo" label="运营处理动作" min-width="240" />
            <el-table-column label="对应页面" width="140" align="center" fixed="right">
              <template #default="{ row }">
                <el-button size="small" type="primary" plain @click="goRoute(row.route, row.query)">{{ row.routeLabel }}</el-button>
              </template>
            </el-table-column>
          </el-table>
        </el-tab-pane>

        <el-tab-pane label="四、上游控台联动观测" name="upstream">
          <el-alert
            type="info"
            :closable="false"
            show-icon
            title="日常开卡、同卡加包、流量查询与停复机均由轻游后台通过 API 自动完成；当配置新套餐、核查疑难卡状态或月度对账时，请对照上游 Quadcell MVNE 控台（mvne-oss.quadcell.com）以下页面。"
            class="mb_10"
          />
          <el-descriptions title="上游 SIM 状态与轻游卡台账状态对照表" :column="2" border class="mb_10">
            <el-descriptions-item label="Idle（状态码 2）">
              <el-tag size="small" type="info" class="mr_10">空闲未开订</el-tag>
              对应轻游卡池中待分配的空白卡，上游尚未挂载任何流量包，导卡入池前须确认处于此状态。
            </el-descriptions-item>
            <el-descriptions-item label="Provisioned（状态码 3）">
              <el-tag size="small" type="primary" class="mr_10">已挂包待登网</el-tag>
              轻游后台已调上游接口完成开订挂包（对应卡台账已开卡），等待买家到达目的地插卡或扫 eSIM 登网激活。
            </el-descriptions-item>
            <el-descriptions-item label="Activated（状态码 4）">
              <el-tag size="small" type="success" class="mr_10">已登网使用中</el-tag>
              买家手机已在漫游网络产生数据会话，套餐正式开始计费倒计时；仅在此状态下上游才允许调用停机与复机接口。
            </el-descriptions-item>
            <el-descriptions-item label="Suspended（状态码 5）与 2004 规则">
              <el-tag size="small" type="warning" class="mr_10">已停机 / 状态限制</el-tag>
              上游执行停机后变为 Suspended；若卡尚在 Idle 或 Provisioned（未登网激活）阶段调用停复机，上游会返回错误码 2004 拒绝执行。
            </el-descriptions-item>
          </el-descriptions>

          <el-table :data="upstreamConsoleRows" border style="width: 100%">
            <el-table-column prop="menuName" label="上游控台菜单" width="160" />
            <el-table-column prop="urlPath" label="控台路径（mvne-oss.quadcell.com）" width="250" />
            <el-table-column prop="upstreamCheck" label="在上游控台看什么" min-width="260" />
            <el-table-column prop="liroamSync" label="在轻游后台怎么配合与核对" min-width="280" />
            <el-table-column label="轻游对应页面" width="140" align="center" fixed="right">
              <template #default="{ row }">
                <el-button size="small" type="primary" plain @click="goRoute(row.route, row.query)">{{ row.routeLabel }}</el-button>
              </template>
            </el-table-column>
          </el-table>
        </el-tab-pane>

        <el-tab-pane label="五、退款、渠道、分销与支付" name="peripherals">
          <el-alert
            type="info"
            :closable="false"
            show-icon
            title="退款、渠道、分销与支付：梳理售后锁卡与卡池回收、OTA 外部渠道拉单与重放认领、二级分销底价差计佣、一清支付路由切流及功能开关五大周边运行规则。"
            class="mb_10"
          />
          <el-descriptions title="周边核心机制铁律（运营防踩坑必读）" :column="2" border class="mb_10">
            <el-descriptions-item label="退款规则矩阵与锁卡">
              <el-tag size="small" type="warning" class="mr_10">自动锁卡与冲正</el-tag>
              申请退款即打上售后中锁卡标记；按退款时卡状态 + 对象（整卡或单套餐）匹配退款规则，自动联动上游退订、空卡归还卡池或作废、冲正佣金并原路退回。
            </el-descriptions-item>
            <el-descriptions-item label="外部渠道映射与买家认领">
              <el-tag size="small" type="primary" class="mr_10">未映射转人工可重放</el-tag>
              飞猪、携程、抖音等渠道 SKU 须先映射本站新卡 SKU；未映射时渠道单停在转人工不丢单，补齐映射后点重放即可自动履约，买家还可凭卡号在站内完成买家认领。
            </el-descriptions-item>
            <el-descriptions-item label="二级分销优先级与底价差">
              <el-tag size="small" type="success" class="mr_10">SKU 优先 / 版本锁死</el-tag>
              计佣按 SKU 策略优先于代理等级优先于全局策略唯一命中；支持按比例提成或底价差模式（成交价减底价），历史订单按成交当时策略版本计佣绝不回溯。
            </el-descriptions-item>
            <el-descriptions-item label="支付通道切流与功能开关">
              <el-tag size="small" type="info" class="mr_10">探测就绪再切流</el-tag>
              拉卡拉一清聚合与微信、支付宝官方直连支持按终端与支付方式实时切流，历史订单退款始终按原支付通道退回；非漫游底座功能在功能开关页一键启停。
            </el-descriptions-item>
          </el-descriptions>

          <el-table :data="peripheralRows" border style="width: 100%">
            <el-table-column prop="domain" label="业务领域" width="160" />
            <el-table-column prop="ruleSummary" label="核心规则与状态联动" min-width="260" />
            <el-table-column prop="opsCaution" label="运营操作要点与常见排障" min-width="280" />
            <el-table-column label="关联工作台" width="220" align="center" fixed="right">
              <template #default="{ row }">
                <div class="lr-action-group">
                  <el-button
                    v-for="act in row.actions"
                    :key="act.label"
                    size="small"
                    type="primary"
                    plain
                    @click="goRoute(act.route, act.query)"
                  >
                    {{ act.label }}
                  </el-button>
                </div>
              </template>
            </el-table-column>
          </el-table>
        </el-tab-pane>

        <el-tab-pane label="六、每日必看清单" name="daily">
          <el-alert
            type="info"
            :closable="false"
            show-icon
            title="日常运营每日必看清单：按早班、盘中、日终固定节奏巡检以下 6 项核心队列，确保实名审核不过夜、异常指令不积压、渠道回传不漏单、财务日清日结。"
            class="mb_10"
          />
          <el-table :data="dailyChecklist" border style="width: 100%">
            <el-table-column label="建议时段" width="130" align="center">
              <template #default="{ row }">
                <el-tag size="small" :type="row.tagType">{{ row.freq }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column prop="title" label="巡检事项" width="220" />
            <el-table-column prop="detail" label="核查标准与处置动作" min-width="360" />
            <el-table-column label="直达工作台" width="150" align="center" fixed="right">
              <template #default="{ row }">
                <el-button size="small" type="primary" plain @click="goRoute(row.route, row.query)">{{ row.btnLabel }}</el-button>
              </template>
            </el-table-column>
          </el-table>
        </el-tab-pane>
      </el-tabs>
    </el-card>
  </div>
</template>

<script setup>
import { ref } from "vue";
import { useRouter } from "vue-router";
import util from "@/libs/util.js";

defineOptions({ name: "ops-manual" });

const router = useRouter();
const activeTab = ref("onboarding");

const listingSteps = [
  {
    no: 1,
    title: "上传并启用上游资费表",
    whereToClick: "点击右侧去上传并启用资费表按钮，打开卡产品与资费页的资费表与区域标签页，点击上传资费表按钮选择供应商报价 Excel。",
    fields:
      "选择对应的供应商（如 SUP_A 对应 Quadcell）并上传报价 Excel；上传成功后直接在弹窗点击立即启用（或在资费表列表操作列点击启用）。",
    doneCriteria:
      "资费表状态变为生效中，系统自动创建对应卡产品并激活全部覆盖国家（含 45407 区域自动同步给 45407_D 纯流量卡）；切到卡产品列表即可看到已生成的卡产品。",
    actions: [
      { label: "去上传并启用资费表", route: "liroamCardProducts", query: { tab: "tariffs" } },
      { label: "查看卡产品列表", route: "liroamCardProducts", query: { tab: "products" } },
    ],
  },
  {
    no: 2,
    title: "核对或新建套餐模板",
    whereToClick: "点击右侧去新建套餐模板按钮，直达套餐模板与映射页的套餐模板标签页，点击左上角新增模板按钮。",
    fields:
      "填写卖给买家的套餐规格名称（如 7 天 5GB、15 天 10GB），录入有效天数、流量 GB、语音分钟、短信条数（纯流量卡语音和短信留 0 即可）。",
    doneCriteria:
      "套餐模板列表中出现刚建好的规格行，后续不同国家或不同卡产品都可以直接复用该模板。",
    actions: [
      { label: "去新建套餐模板", route: "liroamPlanOfferings", query: { tab: "templates" } },
    ],
  },
  {
    no: 3,
    title: "建立套餐映射（绑定上游套餐码与服务配置码）",
    whereToClick: "点击右侧去新增套餐映射按钮，直达套餐模板与映射页的套餐映射标签页，点击左上角新增映射按钮。",
    fields:
      "把卡产品、适用国家（支持单国或自由多选多国）与套餐模板绑在一起；上游套餐码可直接下拉选或点在线新建上游流量包（含有效期模式、达量降速等高级参数），上游服务配置码可直接点在线新建服务配置码（勾选 4G/5G、流量、语音、短信与地区一键生成），无需登录上游英文门户。",
    doneCriteria:
      "套餐映射列表出现新记录，且上游套餐码与服务配置码均已准确显示。",
    actions: [
      { label: "去新增套餐映射", route: "liroamPlanOfferings", query: { tab: "offerings" } },
    ],
  },
  {
    no: 4,
    title: "走旅行卡上架向导生成商品与 SKU",
    whereToClick: "点击右侧去旅行卡上架向导按钮，直达旅行卡上架页的上架向导标签页；已上架商品改价或调实名可点去查看已上架 SKU 与改价。",
    fields:
      "第 1 步选卡产品并勾选卡形态（可同时勾选 eSIM 和实体卡），第 2 步直接点选上方已配好映射的国家或区域组合，第 3 步勾选套餐并确认人民币售价（系统按实时港币汇率自动核算毛利），第 4 步填商品名称、选分类（含实体卡时选运费模板）并勾选立即上架保存。",
    doneCriteria:
      "保存后自动跳转到 SKU 绑定标签页，列表中对应的 eSIM 与实体卡 SKU 状态显示为已上架且售价正确。",
    actions: [
      { label: "去旅行卡上架向导", route: "liroamTravelCardListing", query: { tab: "listing" } },
      { label: "去查看已上架 SKU 与改价", route: "liroamTravelCardListing", query: { tab: "skus" } },
    ],
  },
  {
    no: 5,
    title: "同步上游空卡入池并到买家端验收",
    whereToClick: "点击右侧去卡台账同步空卡按钮，进入卡台账页面顶部点击从上游同步空卡按钮。",
    fields:
      "在卡台账点从上游同步空卡，选择供应商即可一键拉取，系统按上游卡产品编码与物理形态（eSIM / 实体卡 / 软卡）全自动识别分流入池；随后打开买家端网站或小程序即可看到新上架商品并下单体验。",
    doneCriteria:
      "同步结果弹窗显示各卡产品与卡形态入池成功张数，买家端网站与小程序选卡页已展示新上架的旅行卡商品。",
    actions: [
      { label: "去卡台账同步空卡", route: "liroamCards" },
      { label: "供应商管理", route: "liroamSuppliers" },
      { label: "目的地", route: "liroamDestinations" },
    ],
  },
];

const fxLinkageRows = [
  {
    module: "套餐映射（港币成本）",
    trigger: "新增套餐映射或导入上游最新港币资费表",
    behavior: "记录每个套餐对应的港币（HKD）原始拿货价；若资费表更新导致成本涨跌，自动触发毛利重算。",
    opsGuide: "核对上游报价单，确保录入的港币金额与上游一致。",
    route: "liroamPlanOfferings",
    query: { tab: "offerings" },
    btnLabel: "套餐模板与映射",
  },
  {
    module: "定价设置（汇率基准）",
    trigger: "系统按计划定时拉取汇率、运营点击立即同步，或手动设置汇率",
    behavior: "更新当前生效的 HKD 兑 CNY 汇率版本；若超过设定小时数未更新，页面顶部会显示汇率过期红字提醒。",
    opsGuide: "发现汇率过期告警时，进入定价与汇率点击立即同步或手动设置汇率，并检查毛利率变动阈值与最低毛利率红线。",
    route: "liroamPricingSettings",
    btnLabel: "定价与汇率",
  },
  {
    module: "调价建议（毛利守门）",
    trigger: "汇率波动或港币成本调整导致毛利率变化超阈值",
    behavior: "在仅提醒 + 人工确认模式下自动生成待处理调价建议，列出原售价、建议新售价与新旧毛利率对比。",
    opsGuide: "逐条审阅调价建议，确认合理后点击采纳，新人民币售价立即同步至前台商品；不合理可驳回保持原价。",
    route: "liroamRepriceSuggestions",
    btnLabel: "调价建议",
  },
  {
    module: "交易锁价与日对账",
    trigger: "买家提交订单并完成微信或支付宝付款",
    behavior: "已下单锁价：订单表固化下单瞬间的人民币实付金额、港币成本与当时汇率快照，后续汇率怎么变都不改历史账。",
    opsGuide: "每日在日对账与报表中核对实收人民币、折算成本与真实毛利。",
    route: "liroamReconciliation",
    btnLabel: "日对账",
  },
];

const journeyRows = [
  {
    stage: "1. 买家选卡下单（首单）",
    buyerSee: "在网页或小程序按目的地选卡并完成支付；无需实名地区直接看到正在出码提示。",
    systemDo: "锁定订单价格快照，从卡池分配空闲卡（ICCID），自动向上游发起首次开卡挂包指令（SUBSCRIBE）。",
    statusTag: "开卡中 / 已开卡",
    tagType: "primary",
    opsDo: "正常全自动流转无需人工干预；可在卡台账按订单号查看分配的卡号与二维码。",
    route: "liroamCards",
    routeLabel: "卡台账",
  },
  {
    stage: "2. 待实名拦截与审核放行",
    buyerSee: "购买港澳台等需实名套餐后，订单详情提示待实名，二维码暂不展示，买家在线提交证件信息。",
    systemDo: "自动拦截上游开卡指令并将卡标记为待实名阻塞状态，防止未实名先出码造成合规风险。",
    statusTag: "待实名",
    tagType: "danger",
    opsDo: "在卡台账筛选待实名记录，点击实名核验审阅买家证件；点击通过后系统立即自动补发上游开卡并向买家开放二维码。",
    route: "liroamCards",
    routeLabel: "卡台账",
  },
  {
    stage: "3. 实体卡寄送与物流跟踪",
    buyerSee: "购买实体 SIM 卡的买家在订单页查看快递单号与物流轨迹，收到实体卡后插卡使用。",
    systemDo: "实体卡订单生成待发货任务，录入单号后自动向买家展示物流节点。",
    statusTag: "待发货 / 已发货",
    tagType: "warning",
    opsDo: "在卡台账找到对应实体卡记录，点击录入物流填写快递公司与运单号。",
    route: "liroamCards",
    routeLabel: "卡台账",
  },
  {
    stage: "4. 到达目的地登网与查用量",
    buyerSee: "买家抵达目的地插卡或扫 eSIM 激活登网，在我的卡包实时查看剩余流量、语音、短信与到期时间。",
    systemDo: "向买家展示最近同步的用量快照；买家点击刷新或定时任务触发时，向上游查询最新流量包余量。",
    statusTag: "使用中",
    tagType: "success",
    opsDo: "买家咨询用量时，可在卡台账点开详情查看套餐剩余流量与到期时间。",
    route: "liroamCards",
    routeLabel: "卡台账",
  },
  {
    stage: "5. 同卡加包（老卡续费）",
    buyerSee: "买家在我的卡包选择已有卡点击续费加包，选定同区域叠加包付款后无需换卡直接增加流量与天数。",
    systemDo: "识别为同卡加包订单，不分配新 ICCID，直接对该卡向上游发送叠加订购指令（ADD_PACKAGE）并在同卡下新增一条套餐记录。",
    statusTag: "同卡加包",
    tagType: "success",
    opsDo: "在卡台账点开该卡详情，可在套餐表格中看到同一张卡下挂载了多条套餐及各自独立的上游引用号。",
    route: "liroamCards",
    routeLabel: "卡台账",
  },
  {
    stage: "6. 指令失败兜底与售后退款",
    buyerSee: "极端情况下上游网络超时，买家端仍显示处理中；若买家申请退款，进入售后审核流程。",
    systemDo: "上游接口报错或超时达上限后自动转入人工待办队列；买家发起退款时自动给卡片打上售后中锁卡标记。",
    statusTag: "人工待办 / 售后中",
    tagType: "warning",
    opsDo: "在人工待办查看报错原因并一键重试指令；在退款单审核退款，退全款会自动联动上游执行退订或停机销卡。",
    route: "liroamManualTasks",
    routeLabel: "人工待办",
  },
];

const upstreamConsoleRows = [
  {
    menuName: "Area Group 与 Service Profile",
    urlPath: "mvne-oss.quadcell.com/service-profile",
    upstreamCheck: "先在 Area Group（地区群组）圈定允许漫游的国家列表，再在 Service Profile 配置对应地区群组是否开启数据（data）、语音（voice）、短信（sms）及 4G/5G 网络，获取服务配置码 svcCode（如 500 代表 4G 纯数据、501 代表 5G 纯数据）。",
    liroamSync: "日常无需登录上游门户：在轻游后台套餐映射弹窗可直接下拉选择或点击在线新建上游服务配置码（勾选 4G/5G、语音、短信与覆盖国家自动生成 svcCode）；含语音或短信套餐须确保绑定开启了语音短信权限的 svcCode 并采用 45407 全功能卡。",
    route: "liroamPlanOfferings",
    query: { tab: "offerings" },
    routeLabel: "套餐模板与映射",
  },
  {
    menuName: "数据流量包",
    urlPath: "mvne-oss.quadcell.com/data-package",
    upstreamCheck: "查看或新建上游流量包，复制带客户前缀的完整流量包编码（如 imgint-xxx），核对流量额度（MB）、有效天数模式（自然天或 24 小时制）、FUP 达量限速与覆盖地区群组。",
    liroamSync: "日常无需登录上游门户：在轻游后台套餐映射弹窗可直接下拉选择远端已有流量包，或点击在线新建上游流量包（支持展开高级参数设置自然日或 24 小时制、达量限速阈值与速率、APN 开关及多周期循环）一键创建并自动回填 packCode。",
    route: "liroamPlanOfferings",
    query: { tab: "offerings" },
    routeLabel: "套餐模板与映射",
  },
  {
    menuName: "IMSI 库存",
    urlPath: "mvne-oss.quadcell.com/imsi-inventory",
    upstreamCheck: "按状态筛选 Idle（空闲）的号卡批次，核对 ICCID、IMSI、资源类型（45407_D / 45407）与物理形态（实体卡 / eSIM）。",
    liroamSync: "日常在轻游后台卡台账直接点击从上游同步空卡并选择供应商，系统自动按资源类型与物理形态分流写入对应空卡池（缺失卡产品自动补齐，已入库卡号自动跳过），也支持导入卡池 CSV。",
    route: "liroamCards",
    routeLabel: "卡台账",
  },
  {
    menuName: "Sim 配置文件",
    urlPath: "mvne-oss.quadcell.com/sim-info",
    upstreamCheck: "按 ICCID 搜索单卡，查看当前上游 SIM 状态（Idle / Provisioned / Activated / Suspended）以及该卡当前已挂载的所有流量包实例 ID。",
    liroamSync: "与轻游卡台账详情中的状态和上游引用号逐一比对；同卡加包成功后，上游该 ICCID 下会同时显示多条流量包记录。",
    route: "liroamCards",
    routeLabel: "卡台账",
  },
  {
    menuName: "Sim 数据用量",
    urlPath: "mvne-oss.quadcell.com/sim-data-usage",
    upstreamCheck: "按 ICCID 或日期区间查询买家在漫游地基站产生的真实流量消耗明细（亦可结合 customer-data-usage 查看汇总）。",
    liroamSync: "当买家对剩余流量有疑问或申请售后核查是否已用卡时，以此处的消耗记录与轻游卡台账详情对照定责。",
    route: "liroamRefunds",
    routeLabel: "退款单",
  },
  {
    menuName: "流量包订单摘要",
    urlPath: "mvne-oss.quadcell.com/package-order-summary",
    upstreamCheck: "按天或按月汇总查看轻游向上游发起的所有开卡订购、叠加加包与退订笔数及港币结算总额。",
    liroamSync: "每周或每月与轻游后台的日对账及报表核对总开卡数、加包数与港币采购成本，确保上下游账单完全一致。",
    route: "liroamReconciliation",
    routeLabel: "日对账",
  },
];

const peripheralRows = [
  {
    domain: "1. 退款规则与售后单",
    ruleSummary:
      "按退款申请时的卡状态（如已配卡未激活、使用中、套餐未开始）+ 退款对象（整卡或单套餐）匹配一条退款规则，自动决定结论（自动通过、需人工审核、默认拒绝）、卡动作（取消指令、终止、停用后终止、撤销套餐）、池动作（归还卡池或作废）及是否冲正佣金；退款规则页顶部支持开启命中自动通过规则时自动审批并执行退款。",
    opsCaution:
      "未激活空卡退款可设归还卡池以便二次销售；已登网产生流量的卡若特殊同意退款，池动作必须设为作废，严禁将已激活过的废卡归还卡池。",
    actions: [
      { label: "退款单", route: "liroamRefunds" },
      { label: "退款规则", route: "liroamRefundRules" },
    ],
  },
  {
    domain: "2. 外部渠道与 SKU 映射",
    ruleSummary:
      "在外部渠道管理飞猪、携程、抖音等 OTA 渠道启停、拉单间隔（默认 5 分钟）、是否允许买家看用量与是否计佣，并配置渠道 SKU 到本站旅行卡新卡 SKU 的映射。",
    opsCaution:
      "外部渠道上架新商品后，务必第一时间在外部渠道页补齐 SKU 映射；停用映射等同于未映射，拉进来的渠道单会自动转人工。",
    actions: [{ label: "外部渠道", route: "liroamChannels" }],
  },
  {
    domain: "3. 渠道订单重放与认领",
    ruleSummary:
      "渠道订单拉入并完成履约后自动回传卡号或二维码给外部渠道；买家拿到卡号后可在轻游小程序或网页端凭卡号完成买家认领，认领后即可自助查用量与同卡加包。",
    opsCaution:
      "若渠道单因漏配 SKU 映射而停在转人工，补好映射后在渠道订单页点击重放即可继续自动开卡；若回传渠道失败，点击重试回传。",
    actions: [{ label: "渠道订单", route: "liroamChannelOrders" }],
  },
  {
    domain: "4. 二级分销与底价差计佣",
    ruleSummary:
      "分销计佣按指定 SKU 策略优先于代理等级策略优先于全局策略匹配；支持按成交额比例提成或底价差模式（成交价减底价即为分销员佣金），一级为成交分销员，二级为其邀请人。",
    opsCaution:
      "每次修改佣金策略都会生成新版本号，已成交订单按当时版本计佣不回溯；在佣金台账可按月审核并发放分销员佣金。",
    actions: [
      { label: "佣金策略", route: "liroamCommissionPolicies" },
      { label: "佣金台账", route: "liroamCommissionLedger" },
    ],
  },
  {
    domain: "5. 支付通道与路由切流",
    ruleSummary:
      "统一管控央行持牌一清聚合收单（拉卡拉）与微信支付、支付宝官方直连通道，支持按终端（PC、H5、小程序）与支付方式实时切换收单路由，并记录每次支付尝试与原路退审计流水。",
    opsCaution:
      "切换收单路由前，先在支付通道页点击网关探测确认目标通道已就绪；切换路由后，历史已付款订单发生退款时仍自动走原支付通道原路退回。",
    actions: [{ label: "支付通道与路由", route: "liroamPaymentRouting" }],
  },
  {
    domain: "6. 功能开关与系统告警",
    ruleSummary:
      "在功能开关中可一键关闭普通商城非旅行卡能力（如优惠券、积分、拼团、直播、多店铺入驻），关闭后对应菜单与买家入口立即隐藏；运营告警实时监控卡池余量、数据库容量与失败指令。",
    opsCaution:
      "切换功能开关后刷新页面即可看到菜单精简效果，底层历史数据安全保留；收到运营告警时按告警提示前往对应工作台消警。",
    actions: [
      { label: "功能开关", route: "liroamShellFeatures" },
      { label: "运营告警", route: "liroamOpsAlerts" },
    ],
  },
];

const dailyChecklist = [
  {
    freq: "每日早班必看",
    tagType: "primary",
    title: "1. 巡检运营看板告警与上游全盘监控总览",
    detail: "上班先看运营看板顶部的今日实收、出卡数、待处理事项、系统告警条以及上游全盘卡状态分布（Idle / Provisioned / Activated / Suspended）与流量、语音、短信监控总览，确认是否有卡池低库存、指令失败或对账差异告警。",
    route: "liroamOpsDashboard",
    btnLabel: "运营看板",
  },
  {
    freq: "每日早中晚",
    tagType: "danger",
    title: "2. 清零卡台账待实名审核与实体卡发货",
    detail: "进入卡台账处理所有带待实名标记的卡片，核验通过后系统会自动完成开卡出码；当天付款的实体卡订单及时录入快递单号。",
    route: "liroamCards",
    btnLabel: "卡台账",
  },
  {
    freq: "盘中实时响应",
    tagType: "warning",
    title: "3. 处置人工待办与渠道订单异常",
    detail: "若出现上游网络抖动或渠道漏配映射，分别在人工待办点击重试指令、在渠道订单点击重放或重试回传，确保自营与渠道买家不卡单。",
    route: "liroamManualTasks",
    btnLabel: "人工待办",
  },
  {
    freq: "每日定时检查",
    tagType: "success",
    title: "4. 检查汇率同步状态与调价建议",
    detail: "查看定价设置是否有汇率超时未更新提示，并打开调价建议审阅因汇率或资费变动触发的毛利预警，按需确认调价。",
    route: "liroamRepriceSuggestions",
    btnLabel: "调价建议",
  },
  {
    freq: "每日日终核对",
    tagType: "info",
    title: "5. 审核售后退款单与完成日对账",
    detail: "在退款单处理买家售后申请（注意核查上游 Sim 数据用量确认是否已产生消耗），并在日对账确认当日支付流水、上游开卡与分销佣金三方平账。",
    route: "liroamReconciliation",
    btnLabel: "日对账",
  },
  {
    freq: "每周与月度结算",
    tagType: "primary",
    title: "6. 上游采购账单核对与分销佣金结算",
    detail: "对照上游 mvne-oss.quadcell.com 的流量包订单摘要核对港币采购总额，并在佣金台账完成分销员月度佣金审核与结算登记。",
    route: "liroamCommissionLedger",
    btnLabel: "佣金台账",
  },
];

function goRoute(routeName, query) {
  if (!routeName) return;
  if (!router.hasRoute(routeName)) {
    util.initRouter();
  }
  const normalizedQuery = query && Object.keys(query).length ? query : undefined;
  util.openNewPage(routeName, undefined, normalizedQuery);
  router.push({ name: routeName, query: normalizedQuery || {} });
}
</script>

<style scoped lang="scss">
.lr-ops-manual {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.lr-header-card :deep(.el-card__body) {
  padding: 16px 20px;
}

.lr-header-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  flex-wrap: wrap;
}

.lr-page-title {
  margin: 0;
  font-size: 18px;
  font-weight: 600;
  color: var(--lr-ink, var(--el-text-color-primary));
}

.lr-page-subtitle {
  margin: 6px 0 0;
  font-size: 13px;
  line-height: 1.6;
  color: var(--el-text-color-regular);
}

.lr-header-actions {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.lr-steps :deep(.el-step.is-simple) {
  display: flex;
  align-items: center;
}

.lr-steps :deep(.el-step.is-simple .el-step__title) {
  max-width: none;
  white-space: nowrap;
  word-break: keep-all;
  font-size: 13px;
  line-height: 20px;
}

.lr-step-cards {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.lr-step-card :deep(.el-card__body) {
  padding: 14px 16px;
}

.lr-step-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 10px;
  flex-wrap: wrap;
}

.lr-step-title-wrap {
  display: flex;
  align-items: center;
  gap: 10px;
}

.lr-step-title {
  font-size: 15px;
  font-weight: 600;
  color: var(--lr-ink, var(--el-text-color-primary));
}

:deep(.lr-step-label) {
  width: 130px;
  font-weight: 600;
}

.lr-action-group {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 6px;
  flex-wrap: wrap;
}
</style>
