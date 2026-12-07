import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import test from 'node:test';

const repoRoot = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const miniprogramRoot = '/mnt/c/Users/Administrator/Documents/liroam-miniprogram';

// 全部页面均已纳入扫描门禁（0 豁免）
const EXCLUDED_REL_PATHS = new Set([]);

function walk(dir, exts, ignoreDirs = new Set(['node_modules', 'dist', '.git', 'miniprogram_npm', 'coverage', '.nuxt', '.output', 'tinymce']), out = []) {
  if (!fs.existsSync(dir)) return out;
  for (const entry of fs.readdirSync(dir, { withFileTypes: true })) {
    if (ignoreDirs.has(entry.name)) continue;
    const full = path.join(dir, entry.name);
    if (entry.isDirectory()) {
      walk(full, exts, ignoreDirs, out);
    } else if (exts.has(path.extname(entry.name)) && !entry.name.endsWith('.d.ts') && !entry.name.includes('.local.')) {
      out.push(full);
    }
  }
  return out;
}

/**
 * 剥离注释（HTML 注释、块注释、单行注释）以及合法的版权符号 ©，
 * 只保留模板与代码本体供用户可见文案扫描。
 */
export function stripComments(raw, ext) {
  let text = raw.replace(/©/g, '');
  if (ext === '.vue' || ext === '.wxml' || ext === '.html') {
    text = text.replace(/<!--[\s\S]*?-->/g, (m) => '\n'.repeat((m.match(/\n/g) || []).length));
  }
  if (ext === '.vue' || ext === '.ts' || ext === '.js' || ext === '.mjs' || ext === '.java') {
    text = text
      .replace(/\/\*[\s\S]*?\*\//g, (m) => '\n'.repeat((m.match(/\n/g) || []).length))
      .replace(/^\s*\/\/.*$/gm, '')
      .replace(/([^:])\/\/.*$/gm, '$1')
      // 剥离代码中用于反转义清洗的 .replace(/&#...;.../g, ...) 或 .replace("&#...;", ...) 调用，避免误伤防御性反转义逻辑
      .replace(/\.replace\(\/[^/\n]*&#[^/\n]*\/[a-z]*\s*,[^)\n]*\)/g, '')
      .replace(/\.replace\(\s*["']&#(?:x[0-9a-fA-F]+|\d+);["']\s*,\s*(?:"[^"]*"|'[^']*')\s*\)/g, '');
  }
  return text;
}

// 第一类：禁用装饰符号（中圆点 · ・、直角引号 「 」 『 』、破折号 — ——、HTML 十进制/十六进制数字实体乱码如 &#43; &#xff08;、以及 Emoji）
// 注：\p{Extended_Pictographic} 在去掉 © 后拦截各类表情与装饰性图标（✨ 🎉 🔥 💡 📌 ⚠️ ✅ ❌ 等）
const FORBIDDEN_SYMBOL_RE = /[·・「」『』—]|&#(?:x[0-9a-fA-F]+|\d+);|\p{Extended_Pictographic}/u;

// 第二类：系统规格说明书式啰嗦文案与开发者内部实现词（只拦面向用户/运营的中文说明与提示文案，不拦 JS 内置对象如 JSON.parse）
// 匹配包含中文字符的上下文中夹带的内部实现词，或直接就是中文内部实现词
const FORBIDDEN_JARGON_PATTERNS = [
  { label: '幂等', re: /幂等/ },
  { label: '数据表', re: /数据表/ },
  { label: '表字段', re: /表字段/ },
  { label: '字段（中文文案）', re: /[\u4e00-\u9fa5][^\n"'`]{0,15}字段|字段[^\n"'`]{0,15}[\u4e00-\u9fa5]/ },
  { label: 'JSON（中文文案）', re: /[\u4e00-\u9fa5][^\n"'`]{0,15}\bJSON\b|\bJSON\b[^\n"'`]{0,15}[\u4e00-\u9fa5]/i },
  { label: 'Open API', re: /Open\s*API/i },
  { label: '回执', re: /回执/ },
  { label: '快照锁价', re: /快照锁价/ },
  { label: '不跨厂', re: /不跨厂/ },
  { label: '本页(面)用于', re: /本页面?用于/ },
  { label: '壳里/壳商品/壳SKU/壳物流/底座', re: /壳里|壳商品|壳\s*SKU|壳物流|商城底座|底座后台/ },
  { label: '本进程已装配/适配器', re: /本进程已装配|适配器/ },
  { label: '数据库表名/列名泄漏', re: /\b(?:li_[a-z_]+|out_trade_no|amount_hkd|order_sn,trade_no)\b/ },
  { label: '内部设置键泄漏(alert.*)', re: /\balert\.[a-z_*]+\b/ },
  { label: '仓库文档路径泄漏(docs/*)', re: /\bdocs\/[a-z0-9_-]+\.md\b/i },
  { label: '定时表达式术语(6 段 cron)', re: /6\s*段\s*cron/i },
  { label: '微信底层API名泄漏(wx.requestPayment/openEmbedded)', re: /[\u4e00-\u9fa5][^\n"'`]*wx\.(?:requestPayment|openEmbeddedMiniProgram)|wx\.(?:requestPayment|openEmbeddedMiniProgram)[^\n"'`]*[\u4e00-\u9fa5]/ },
  { label: '拉卡拉内部接口码泄漏(PREORDER/CCSS_COUNTER)', re: /\b(?:PREORDER|CCSS_COUNTER)\b/ },
];

function collectRepoTargets() {
  const files = [
    ...walk(path.join(repoRoot, 'apps/buyer-web/app'), new Set(['.vue', '.ts'])),
    ...walk(path.join(repoRoot, 'shop/lilishop-ui/manager/src/views/liroam'), new Set(['.vue', '.js'])),
    path.join(repoRoot, 'shop/lilishop-ui/manager/src/utils/liroam.js'),
    path.join(repoRoot, 'shop/lilishop-ui/manager/src/views/Main.vue'),
    path.join(repoRoot, 'shop/lilishop-ui/manager/src/views/login.vue'),
    path.join(repoRoot, 'shop/lilishop-ui/manager/src/views/home/home.vue'),
    ...walk(path.join(repoRoot, 'shop/lilishop-ui/manager/src/views/sys/setting-manage/setting'), new Set(['.vue'])),
    ...walk(path.join(repoRoot, 'shop/lilishop-ui/buyer/src/pages/liroam'), new Set(['.vue', '.js'])),
    path.join(repoRoot, 'shop/lilishop-ui/buyer/src/utils/liroam.js'),
    path.join(repoRoot, 'shop/lilishop-ui/buyer/src/pages/Login.vue'),
    path.join(repoRoot, 'shop/lilishop-ui/buyer/src/pages/SignUp.vue'),
    path.join(repoRoot, 'shop/lilishop-ui/buyer/src/pages/home/Main.vue'),
    path.join(repoRoot, 'shop/lilishop-ui/seller/src/views/Main.vue'),
    path.join(repoRoot, 'shop/lilishop-ui/seller/src/views/login.vue'),
    path.join(repoRoot, 'shop/lilishop-ui/seller/src/views/home/home.vue'),
  ];

  return files.filter((f) => {
    if (!fs.existsSync(f)) return false;
    const rel = path.relative(repoRoot, f).replace(/\\/g, '/');
    return !EXCLUDED_REL_PATHS.has(rel);
  });
}

function collectJavaMainTargets() {
  const modulesDir = path.join(repoRoot, 'modules');
  if (!fs.existsSync(modulesDir)) return [];
  const out = [];
  for (const entry of fs.readdirSync(modulesDir, { withFileTypes: true })) {
    if (!entry.isDirectory()) continue;
    const mainJava = path.join(modulesDir, entry.name, 'src/main/java');
    walk(mainJava, new Set(['.java']), new Set(['node_modules', 'target', '.git']), out);
  }
  return out;
}

function collectMiniprogramTargets() {
  if (!fs.existsSync(miniprogramRoot)) return [];
  const dirs = ['pages', 'pkg-shop', 'pkg-card', 'pkg-user', 'components', 'custom-tab-bar', 'utils', 'services'];
  const files = dirs.flatMap((d) => walk(path.join(miniprogramRoot, d), new Set(['.wxml', '.ts', '.json'])));
  for (const rootFile of ['app.ts', 'app.json']) {
    const full = path.join(miniprogramRoot, rootFile);
    if (fs.existsSync(full)) files.push(full);
  }
  return files;
}

function scanSymbols(files, baseDir) {
  const hits = [];
  for (const file of files) {
    const ext = path.extname(file);
    const stripped = stripComments(fs.readFileSync(file, 'utf8'), ext);
    const lines = stripped.split('\n');
    for (let i = 0; i < lines.length; i += 1) {
      const line = lines[i];
      const m = line.match(FORBIDDEN_SYMBOL_RE);
      if (m) {
        hits.push(`${path.relative(baseDir, file)}:${i + 1} [${m[0]}]: ${line.trim().slice(0, 120)}`);
      }
    }
  }
  return hits;
}

function scanJargon(files, baseDir) {
  const hits = [];
  for (const file of files) {
    const ext = path.extname(file);
    const stripped = stripComments(fs.readFileSync(file, 'utf8'), ext);
    const lines = stripped.split('\n');
    for (let i = 0; i < lines.length; i += 1) {
      const line = lines[i];
      for (const { label, re } of FORBIDDEN_JARGON_PATTERNS) {
        if (re.test(line)) {
          hits.push(`${path.relative(baseDir, file)}:${i + 1} [${label}]: ${line.trim().slice(0, 120)}`);
        }
      }
    }
  }
  return hits;
}

test('主仓四端核心视图与后端模块代码：用户可见文案 0 个禁用符号（·、「」、『』、—、——、HTML实体、emoji）', () => {
  const targets = [...collectRepoTargets(), ...collectJavaMainTargets()];
  assert.ok(targets.length >= 200, `扫描文件数过少: ${targets.length}`);
  const hits = scanSymbols(targets, repoRoot);
  assert.deepEqual(hits, []);
});

test('主仓四端核心视图：用户可见文案 0 个系统规格说明书式实现词（幂等、字段、数据表、JSON、Open API、回执等）', () => {
  const targets = collectRepoTargets();
  const hits = scanJargon(targets, repoRoot);
  assert.deepEqual(hits, []);
});

test('微信小程序端：用户可见文案 0 个禁用符号与 0 个系统规格说明书式实现词', () => {
  const targets = collectMiniprogramTargets();
  if (targets.length === 0) return;
  assert.ok(targets.length >= 50, `小程序扫描文件数过少: ${targets.length}`);
  const symbolHits = scanSymbols(targets, miniprogramRoot);
  assert.deepEqual(symbolHits, []);
  const jargonHits = scanJargon(targets, miniprogramRoot);
  assert.deepEqual(jargonHits, []);
});

test('门禁自检：能准确拦截禁用符号与说明书式实现词，放过正常代码与注释', () => {
  for (const sample of ['A · B', '点击「保存」', '『精选』', '2026 — 2027', '——', '7 天 5GB &#43; 100 分钟', '含 &#xff08;全角括号&#xff09;', '✨ 热门', '⚠️ 注意']) {
    assert.ok(FORBIDDEN_SYMBOL_RE.test(sample), `应拦截符号: ${sample}`);
  }
  for (const sample of ['A / B', '点击保存', '2026 - 2027', '正常中文文案']) {
    assert.ok(!FORBIDDEN_SYMBOL_RE.test(sample), `不应误伤: ${sample}`);
  }
  for (const sample of [
    '按 ICCID 哈希自动幂等去重入库',
    '尚未收到支付成功回执',
    '请填写必填表字段',
    '导出 JSON 格式数据',
    '调用 Open API 同步',
    '本页面用于管理渠道配置',
    '映射至 li_goods_sku.id',
  ]) {
    assert.ok(FORBIDDEN_JARGON_PATTERNS.some(({ re }) => re.test(sample)), `应拦截实现词: ${sample}`);
  }
  // 注释中的说明与正常 JSON.parse 调用不误伤
  const stripped = stripComments('// 注释里的「·」与幂等\nconst obj = JSON.parse(raw);\nconst label = "保存设置";', '.ts');
  assert.ok(!FORBIDDEN_SYMBOL_RE.test(stripped));
  assert.ok(!FORBIDDEN_JARGON_PATTERNS.some(({ re }) => re.test(stripped)));
});
