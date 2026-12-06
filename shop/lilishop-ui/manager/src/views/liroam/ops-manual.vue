<template>
  <div class="ops-manual">
    <header class="manual-hero">
      <div class="hero-main">
        <div class="hero-badge">轻游 Liroam 运营实操指南</div>
        <h1>运营手册：从配货上架、汇率调价到履约售后全流程</h1>
        <p class="hero-sub">
          本页用大白话把「怎么上架一个套餐」「港币成本与人民币售价怎么换算」「用户买卡后前后台分别发生什么」「每天上班看哪几件事」全部串起来，点击各步骤右侧按钮可直接跳到对应工作台。
        </p>
      </div>
      <nav class="chapter-nav" aria-label="章节导航">
        <button
          v-for="c in chapters"
          :key="c.id"
          type="button"
          class="chapter-pill"
          :class="{ active: activeChapter === c.id }"
          @click="scrollToChapter(c.id)"
        >
          <span class="pill-no">{{ c.no }}</span>
          <span>{{ c.title }}</span>
        </button>
      </nav>
    </header>

    <section id="sec-listing" class="manual-section">
      <div class="sec-head">
        <div>
          <span class="sec-kicker">第一章 / 5 步闭环</span>
          <h2>一、上架一个套餐的先后顺序（5 步闭环）</h2>
        </div>
        <span class="sec-tip">记住口诀：先有供应商和卡型 -> 再定目的地和套餐模板 -> 绑上游编码并定人民币售价 -> 导卡入池 -> 前台核对</span>
      </div>

      <div class="steps-grid">
        <article v-for="step in listingSteps" :key="step.no" class="step-card">
          <div class="step-top">
            <span class="step-num">步骤 {{ step.no }}</span>
            <div class="step-links">
              <el-button
                v-for="act in step.actions"
                :key="act.label"
                size="small"
                type="primary"
                plain
                @click="goRoute(act.route)"
              >
                {{ act.label }}
              </el-button>
            </div>
          </div>
          <h3>{{ step.title }}</h3>
          <p class="step-desc">{{ step.desc }}</p>
          <ul class="step-points">
            <li v-for="pt in step.points" :key="pt">{{ pt }}</li>
          </ul>
        </article>
      </div>
    </section>

    <section id="sec-fx" class="manual-section">
      <div class="sec-head">
        <div>
          <span class="sec-kicker">第二章 / 成本与售价保护</span>
          <h2>二、汇率与周边配置是怎么联动的</h2>
        </div>
        <div class="sec-actions">
          <el-button size="small" type="primary" plain @click="goRoute('liroamPricing')">去「定价与汇率」</el-button>
          <el-button size="small" plain @click="goRoute('liroamRepriceSuggestions')">去「调价建议」</el-button>
        </div>
      </div>

      <div class="fx-grid">
        <div class="fx-card">
          <div class="fx-tag">币种分工</div>
          <h3>上游进价是港币（HKD），前台买家看到的全部是人民币（CNY）</h3>
          <p>
            上游供应商（如 Quadcell 冠思）给我们的结算报价单全部按<strong>港币（HKD）</strong>计价；而在轻游网页端和微信小程序里，买家看到和支付的永远是<strong>人民币（CNY）</strong>。
          </p>
        </div>

        <div class="fx-card">
          <div class="fx-tag">自动算毛利</div>
          <h3>系统定时同步港币兑人民币汇率，自动重算进货成本与毛利率</h3>
          <p>
            系统按设定频率自动拉取最新港币兑人民币汇率（你也可以在「定价与汇率」里点「立即同步汇率」或手动录入汇率）。每次汇率更新后，系统会自动帮你把每个套餐的港币成本折算成最新人民币成本，算出当前毛利率。
          </p>
        </div>

        <div class="fx-card highlight">
          <div class="fx-tag warn">防乱改价保护</div>
          <h3>调价策略开关：默认「仅提醒 + 人工确认」，绝不半夜偷改前台售价</h3>
          <p>
            当汇率波动或上游资费表涨跌超过设定阈值时，系统默认采用<strong>「仅提醒 + 人工确认」</strong>策略：只会生成一条待确认的「调价建议」并在首页提醒你，<strong>绝对不会半夜自动乱改前台正在售卖的商品价格</strong>。只有你在「调价建议」里点确认通过（或主动把策略切到自动重算），才会生成新的价格版本并写回前台。
          </p>
        </div>

        <div class="fx-card">
          <div class="fx-tag">历史订单安全</div>
          <h3>已下单锁价：买家一旦下单，售价与成本快照立即锁定</h3>
          <p>
            坚持<strong>「已下单锁价」</strong>原则：买家只要提交了订单，当时的实付金额、港币成本、当时汇率以及分销佣金比例就立刻写入订单快照锁死。后续不管汇率怎么变、或者你后来调高/调低了商品售价，都绝对不会影响任何历史订单和财务毛利报表。
          </p>
        </div>
      </div>
    </section>

    <section id="sec-journey" class="manual-section">
      <div class="sec-head">
        <div>
          <span class="sec-kicker">第三章 / 前后台全链路对照</span>
          <h2>三、用户从买卡到用完：用户端 vs 运营后台对照全流程</h2>
        </div>
        <span class="sec-tip">搞清楚用户在手机上点每一步时，系统自动干了什么、什么情况下需要运营出手</span>
      </div>

      <div class="journey-table-wrap">
        <table class="journey-table">
          <thead>
            <tr>
              <th style="width: 15%">流转阶段</th>
              <th style="width: 28%">用户在买卡端做什么 / 看到什么</th>
              <th style="width: 37%">系统自动做什么（正常无需人工干预）</th>
              <th style="width: 20%">运营在后台看哪里 / 怎么处理</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="row in journeyRows" :key="row.stage">
              <td class="col-stage">
                <div class="stage-badge">{{ row.badge }}</div>
                <div class="stage-name">{{ row.stage }}</div>
              </td>
              <td>{{ row.buyer }}</td>
              <td>{{ row.system }}</td>
              <td>
                <div class="ops-cell">
                  <span>{{ row.ops }}</span>
                  <el-button
                    v-if="row.route"
                    size="small"
                    link
                    type="primary"
                    @click="goRoute(row.route)"
                  >
                    {{ row.routeLabel }}
                  </el-button>
                </div>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
    </section>

    <section id="sec-daily" class="manual-section">
      <div class="sec-head">
        <div>
          <span class="sec-kicker">第四章 / 每日巡检</span>
          <h2>四、日常运营每日必看清单</h2>
        </div>
        <span class="sec-tip">每天早上打开后台，按下面 7 件事顺一遍，3 分钟就能掌握全盘状态</span>
      </div>

      <div class="daily-grid">
        <div v-for="item in dailyChecklist" :key="item.title" class="daily-card">
          <div class="daily-head">
            <span class="daily-freq">{{ item.freq }}</span>
            <el-button size="small" type="primary" link @click="goRoute(item.route)">
              {{ item.btn }}
            </el-button>
          </div>
          <h3>{{ item.title }}</h3>
          <p>{{ item.desc }}</p>
        </div>
      </div>
    </section>
  </div>
</template>

<script setup>
import { ref } from "vue";
import { useRouter } from "vue-router";
import util from "@/libs/util.js";

const router = useRouter();
const activeChapter = ref("sec-listing");

const chapters = [
  { id: "sec-listing", no: "01", title: "上架一个套餐的先后顺序（5 步闭环）" },
  { id: "sec-fx", no: "02", title: "汇率与周边配置是怎么联动的" },
  { id: "sec-journey", no: "03", title: "用户从买卡到用完：前后台对照全流程" },
  { id: "sec-daily", no: "04", title: "日常运营每日必看清单" },
];

const listingSteps = [
  {
    no: "1",
    title: "先配上游供应商与卡产品",
    desc: "先把货源底子打好：在供应商后台建好流量包拿到套餐编码 packCode，再在轻游后台确认卡产品已就位。",
    points: [
      "在 Quadcell（冠思）上游后台建好流量包，记下套餐编码 packCode（例如 7 天 5GB 的上游编码）和卡资源号（如 45407_D 纯数据卡、45412_C 等）。",
      "在轻游后台「商品 > 旅行卡配置 > 供应商」确认供应商已启用；在「卡产品与资费」上传最新港币资费报价表并激活，核对卡型支持的形态（eSIM / 实体卡）与是否带语音短信。",
    ],
    actions: [
      { label: "供应商管理", route: "liroamSuppliers" },
      { label: "卡产品与资费", route: "liroamCatalogProducts" },
    ],
  },
  {
    no: "2",
    title: "确认目的地与套餐模板",
    desc: "定义前台买家选卡时看到的国家/区域组，以及标准的「天数 + 流量/语音/短信」规格模板。",
    points: [
      "在「商品 > 旅行卡配置 > 目的地」核对国家（如日本 JP、中国香港 HK）或跨国区域组（如亚洲多国、全球通用）是否开启展示。",
      "在「套餐模板与映射」查看或新建标准套餐模板（如「7 天 5GB」「1 天 1GB 加油包」），选定计费起算规则（激活起算）。",
    ],
    actions: [
      { label: "目的地管理", route: "liroamDestinations" },
      { label: "套餐模板与映射", route: "liroamCatalogPlans" },
    ],
  },
  {
    no: "3",
    title: "绑定供应商资费与核定人民币售价",
    desc: "用「旅行卡上架」向导一步把「套餐模板 + 上游 packCode + 实名要求 + 人民币零售价」绑成可售商品。",
    points: [
      "在「套餐模板与映射」或直接用「旅行卡上架」向导，把刚才的套餐模板跟上游套餐编码 packCode 绑在一起（Quadcell 新卡填 svcCode 与 mode）。",
      "选择该地区是否强制实名：非实名地区（如日本、韩国、欧美）选「不要求」；香港、台湾等法规要求实名地区选「实名后交付（先拦截二维码，审核通过再发码）」。",
      "系统会根据港币成本和当前汇率给出参考毛利，填入最终面向买家售卖的人民币（CNY）零售价并上架。",
    ],
    actions: [
      { label: "旅行卡上架向导", route: "liroamListingWizard" },
      { label: "定价与汇率", route: "liroamPricing" },
    ],
  },
  {
    no: "4",
    title: "往卡池导入卡库存",
    desc: "池卡供应商（如 Quadcell）必须先往卡池里导进空白卡，买家下单时系统才能自动抓卡发码。",
    points: [
      "在「订单 > 卡与履约 > 卡台账」（卡池导入）按供应商和卡产品批量导入空白 ICCID 与对应的 eSIM 二维码激活串（LPA 串）。",
      "eSIM 虚拟商品下单后由系统自动从卡池取卡并在线发码；实体 SIM 卡商品下单后由系统分配空白实体卡，运营在卡台账录入顺丰等快递单号发货。",
    ],
    actions: [
      { label: "卡台账与导池卡", route: "liroamCards" },
    ],
  },
  {
    no: "5",
    title: "前台核对上架结果",
    desc: "上架导卡完成后，去买家站对应国家页看一眼展示价格、规格说明与可售状态，确保万无一失。",
    points: [
      "打开轻游买家站 mymanyou.com（或微信小程序），进入刚才上架的国家/地区页面。",
      "核对前台展示的人民币价格、天数流量标签、使用区域说明、以及是否提示「需实名认证」与预期完全一致。",
    ],
    actions: [
      { label: "平台商品列表", route: "managerGoods" },
    ],
  },
];

const journeyRows = [
  {
    badge: "阶段 1",
    stage: "用户下单并支付",
    buyer: "用户在网页或小程序选定国家与套餐，登录账号并绑定接收二维码的电子邮箱，通过微信或支付宝完成人民币付款；若是老卡续费则选择「同卡加包」。",
    system: "收到支付成功通知后自动生成订单与履约单：新买卡会立即从卡池锁定 1 张空闲空白卡（ICCID）；若是购买「同卡加包」，则直接锁定用户选定的那张老卡。",
    ops: "一般无需人工操作；可在「商品订单」或「卡台账」查看实时锁卡记录。",
    route: "liroamCards",
    routeLabel: "查看卡台账",
  },
  {
    badge: "阶段 2",
    stage: "系统自动开卡与实名分流",
    buyer: "非实名地区（如日本/韩国/欧美）：付款后几秒钟直接在「我的卡」看到 eSIM 安装二维码，同时收到带二维码图片的电子件。实名地区（如香港/台湾）：页面提示「待实名锁定」，需先上传证件。",
    system: "自动调用上游接口（如 Quadcell 8.7）给这张卡挂载流量包。若是非实名套餐，状态直接变为「已交付」并立即发送交码邮件；若是强制实名套餐，二维码被系统安全扣住不发，状态停在「待实名拦截」。",
    ops: "非实名订单全自动跑完；实名订单等待用户提交资料。",
    route: "liroamCards",
    routeLabel: "查看履约状态",
  },
  {
    badge: "阶段 3",
    stage: "用户提交实名 & 运营审核",
    buyer: "购买香港/台湾等实名卡的用户，在网页或小程序「我的卡」填写姓名、证件号并上传证件照片，等待审核结果。",
    system: "将加密保护的实名资料送入后台待审队列；当运营点击「审核通过」的瞬间，系统自动解锁该卡的 eSIM 二维码，并立即给用户绑定邮箱补发交码邮件！若驳回则通知用户重传。",
    ops: "在「卡台账」筛选待实名卡，核对证件无误后点「通过」（或驳回写明原因）。",
    route: "liroamCards",
    routeLabel: "去审核实名",
  },
  {
    badge: "阶段 4",
    stage: "激活使用与用量监控",
    buyer: "用户扫码把 eSIM 装进手机，落地开启数据漫游即可上网；随时打开「我的卡」查看剩余流量、语音分钟数、短信条数和到期时间，不够用可随时点「同卡加包」。",
    system: "定时及在用户打开页面时向上游查询最新剩余用量（8.5 接口）并更新台账；当剩余流量低于 20% 或临近到期时，自动发送站内信与邮件提醒用户续费加包。",
    ops: "可在「卡台账」点开任意卡详情查看实时流量包明细，也可手动点「同步用量」。",
    route: "liroamCards",
    routeLabel: "查看用量明细",
  },
  {
    badge: "阶段 5",
    stage: "售后与异常处理（停复机 / 退订 / 异常工单）",
    buyer: "行程取消未激活使用可申请退款；手机丢失可联系客服暂停卡片；若遇到极少数发码延迟，等待客服处理后即可收到新码。",
    system: "若上游接口偶发网络超时或卡池缺货，系统不会把错误抛给买家，而是自动转入后台「人工待办」并触发告警；确认退款后系统自动按原支付通道（微信/支付宝/拉卡拉）原路退回资金。",
    ops: "卡没激活想退款：在「退款单」审核并终止上游套餐；卡丢了：在「卡台账」一键暂停/恢复；开卡异常：在「人工待办」补池卡后点「重试 / 换卡重发」。",
    route: "liroamManualTasks",
    routeLabel: "去人工待办",
  },
];

const dailyChecklist = [
  {
    freq: "每日必看 01",
    title: "看板待办与实名审核",
    desc: "看首页看板有没有「待审实名」或「待录物流」的实体卡订单。香港/台湾等实名卡用户传完证件后，尽快审核通过以便系统自动解锁发码。",
    route: "liroamCards",
    btn: "去卡台账",
  },
  {
    freq: "每日必看 02",
    title: "人工待办与运营告警",
    desc: "看「人工待办」和「运营告警」是否为 0。如果有上游超时或卡池缺货转入的工单，先补卡池或点「查档 / 重试」，一键恢复履约。",
    route: "liroamManualTasks",
    btn: "去人工待办",
  },
  {
    freq: "每日必看 03",
    title: "卡池低库存预警",
    desc: "检查主力热销卡产品（如 Quadcell 45407_D / 45412_C）的空白池卡余量。低于安全水位时及时导出新一批 ICCID 与二维码导入卡池。",
    route: "liroamCards",
    btn: "检查卡池余量",
  },
  {
    freq: "每日必看 04",
    title: "汇率波动与调价建议确认",
    desc: "看「调价建议」里是否有因汇率或上游资费变动生成的待确认建议。核对新毛利率合适后点确认生效，不合适可直接忽略。",
    route: "liroamRepriceSuggestions",
    btn: "去调价建议",
  },
  {
    freq: "每日必看 05",
    title: "外部渠道订单（京东 / 小红书）",
    desc: "如有京东、小红书等外部店铺订单接入，在「渠道订单」核对拉单出卡状态与回传结果，支持买家凭平台订单号自助认领。",
    route: "liroamChannelOrders",
    btn: "去渠道订单",
  },
  {
    freq: "每日必看 06",
    title: "售后退款单与财务日对账",
    desc: "在「退款单」处理未激活卡的退款申请（原路退回）；在「日对账」核对每日支付流水与通道账单是否平账。",
    route: "liroamRefunds",
    btn: "去退款单",
  },
  {
    freq: "低频巡检 07",
    title: "系统设置（邮箱 / 短信 / 支付通道）",
    desc: "更换发件邮箱授权码去「系统设置 > 邮箱配置」；检查支付网关探针去「支付通道与路由」；调整模块显隐去「功能开关」。",
    route: "setting",
    btn: "去系统设置",
  },
];

function scrollToChapter(id) {
  activeChapter.value = id;
  const el = document.getElementById(id);
  if (el) {
    el.scrollIntoView({ behavior: "smooth", block: "start" });
  }
}

function goRoute(name) {
  if (!name) return;
  util.openNewPage(name);
  router.push({ name });
}
</script>

<style scoped lang="scss">
.ops-manual {
  padding: 20px;
  display: flex;
  flex-direction: column;
  gap: 20px;
  color: var(--el-text-color-primary);
}

.manual-hero {
  background: var(--el-bg-color);
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 12px;
  padding: 24px;
  display: flex;
  flex-direction: column;
  gap: 18px;
}

.hero-badge {
  display: inline-block;
  font-size: 12px;
  font-weight: 600;
  color: var(--lr-primary);
  background: var(--lr-mist);
  padding: 4px 10px;
  border-radius: 6px;
  margin-bottom: 8px;
}

.hero-main h1 {
  margin: 0 0 8px;
  font-size: 22px;
  font-weight: 600;
  color: var(--el-text-color-primary);
}

.hero-sub {
  margin: 0;
  font-size: 14px;
  line-height: 1.65;
  color: var(--el-text-color-regular);
}

.chapter-nav {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  padding-top: 14px;
  border-top: 1px solid var(--el-border-color-extra-light);
}

.chapter-pill {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  padding: 8px 14px;
  border-radius: 6px;
  border: 1px solid var(--el-border-color-lighter);
  background: var(--el-fill-color-blank);
  color: var(--el-text-color-regular);
  font-size: 13px;
  font-weight: 500;
  cursor: pointer;
  transition: all 0.15s ease;

  .pill-no {
    font-size: 12px;
    font-weight: 700;
    color: var(--lr-primary);
    background: var(--lr-mist);
    padding: 2px 6px;
    border-radius: 4px;
  }

  &:hover,
  &.active {
    border-color: var(--lr-primary);
    color: var(--lr-primary);
    background: var(--lr-mist);
  }
}

.manual-section {
  background: var(--el-bg-color);
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 12px;
  padding: 22px 24px;
  scroll-margin-top: 16px;
}

.sec-head {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 12px;
  margin-bottom: 18px;
  padding-bottom: 14px;
  border-bottom: 1px solid var(--el-border-color-extra-light);

  .sec-kicker {
    display: block;
    font-size: 12px;
    font-weight: 600;
    color: var(--lr-primary);
    margin-bottom: 4px;
  }

  h2 {
    margin: 0;
    font-size: 18px;
    font-weight: 600;
    color: var(--el-text-color-primary);
  }

  .sec-tip {
    font-size: 13px;
    color: var(--el-text-color-secondary);
  }

  .sec-actions {
    display: flex;
    gap: 8px;
  }
}

.steps-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(280px, 1fr));
  gap: 14px;
}

.step-card {
  background: var(--el-fill-color-blank);
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 8px;
  padding: 16px;
  display: flex;
  flex-direction: column;
  gap: 10px;

  .step-top {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 8px;
    flex-wrap: wrap;
  }

  .step-num {
    font-size: 12px;
    font-weight: 700;
    color: var(--lr-primary);
    background: var(--lr-mist);
    padding: 3px 8px;
    border-radius: 6px;
  }

  .step-links {
    display: flex;
    gap: 6px;
    flex-wrap: wrap;
  }

  h3 {
    margin: 0;
    font-size: 15px;
    font-weight: 600;
    color: var(--el-text-color-primary);
  }

  .step-desc {
    margin: 0;
    font-size: 13px;
    line-height: 1.6;
    color: var(--el-text-color-regular);
  }

  .step-points {
    margin: 0;
    padding-left: 18px;
    font-size: 12.5px;
    line-height: 1.65;
    color: var(--el-text-color-secondary);
    display: flex;
    flex-direction: column;
    gap: 6px;
  }
}

.fx-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 14px;
}

.fx-card {
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 8px;
  padding: 16px 18px;
  background: var(--el-fill-color-blank);

  &.highlight {
    background: var(--lr-mist);
    border-color: var(--lr-primary-light-5);
  }

  .fx-tag {
    display: inline-block;
    font-size: 12px;
    font-weight: 600;
    color: var(--lr-primary);
    background: var(--lr-mist);
    padding: 2px 8px;
    border-radius: 6px;
    margin-bottom: 8px;

    &.warn {
      color: var(--lr-accent-text);
      background: var(--el-bg-color);
    }
  }

  h3 {
    margin: 0 0 8px;
    font-size: 15px;
    font-weight: 600;
    color: var(--el-text-color-primary);
  }

  p {
    margin: 0;
    font-size: 13px;
    line-height: 1.65;
    color: var(--el-text-color-regular);
  }
}

.journey-table-wrap {
  overflow-x: auto;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 8px;
}

.journey-table {
  width: 100%;
  border-collapse: collapse;
  font-size: 13px;
  line-height: 1.65;

  th,
  td {
    padding: 14px 16px;
    text-align: left;
    vertical-align: top;
    border-bottom: 1px solid var(--el-border-color-extra-light);
  }

  th {
    background: var(--el-fill-color-light);
    font-weight: 600;
    color: var(--el-text-color-primary);
  }

  tbody tr:last-child td {
    border-bottom: none;
  }

  .col-stage {
    .stage-badge {
      display: inline-block;
      font-size: 11px;
      font-weight: 700;
      color: var(--lr-primary);
      background: var(--lr-mist);
      padding: 2px 7px;
      border-radius: 4px;
      margin-bottom: 4px;
    }

    .stage-name {
      font-weight: 600;
      color: var(--el-text-color-primary);
    }
  }

  .ops-cell {
    display: flex;
    flex-direction: column;
    align-items: flex-start;
    gap: 6px;
  }
}

.daily-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(250px, 1fr));
  gap: 14px;
}

.daily-card {
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 8px;
  padding: 16px;
  background: var(--el-fill-color-blank);
  display: flex;
  flex-direction: column;
  gap: 8px;

  .daily-head {
    display: flex;
    align-items: center;
    justify-content: space-between;
  }

  .daily-freq {
    font-size: 12px;
    font-weight: 600;
    color: var(--lr-primary);
    background: var(--lr-mist);
    padding: 2px 8px;
    border-radius: 6px;
  }

  h3 {
    margin: 0;
    font-size: 15px;
    font-weight: 600;
    color: var(--el-text-color-primary);
  }

  p {
    margin: 0;
    font-size: 13px;
    line-height: 1.6;
    color: var(--el-text-color-regular);
  }
}

@media (max-width: 960px) {
  .fx-grid {
    grid-template-columns: 1fr;
  }
}
</style>
