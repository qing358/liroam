import crypto from 'node:crypto';
import fs from 'node:fs';
import path from 'node:path';
import { dataKeyEntries, dataKeyVersions } from './data-keys.mjs';

export function parseEnv(text) {
  const result = {};
  for (const rawLine of text.split(/\r?\n/)) {
    const line = rawLine.trim();
    if (!line || line.startsWith('#')) continue;
    const eq = line.indexOf('=');
    if (eq <= 0) throw new Error(`无法解析的配置行：${rawLine}`);
    const key = line.slice(0, eq).trim();
    let value = line.slice(eq + 1).trim();
    if (/^(['"]).*\1$/.test(value)) value = value.slice(1, -1);
    result[key] = value;
  }
  return result;
}

export function validatePorts(env) {
  const seen = new Map();
  for (const [key, value] of Object.entries(env)) {
    if (!/^LIROAM_.*_PORT$/.test(key) || key === 'LIROAM_MAIL_PORT') continue;
    const port = Number(value);
    if (!Number.isInteger(port) || port < 1024 || port > 65535) {
      throw new Error(`${key}=${value} 不是合法端口（1024-65535）`);
    }
    if (seen.has(port)) throw new Error(`端口 ${port} 同时登记给 ${seen.get(port)} 和 ${key}`);
    seen.set(port, key);
  }
  if (seen.size === 0) throw new Error('ports.env 未登记任何 LIROAM_*_PORT');
  const ranges = [];
  for (const [key, value] of Object.entries(env)) {
    if (!/^LIROAM_.*_PORTS$/.test(key)) continue;
    const m = /^(\d+)-(\d+)$/.exec(value);
    const [lo, hi] = m ? [Number(m[1]), Number(m[2])] : [NaN, NaN];
    if (!m || lo < 1024 || hi > 65535 || lo > hi) throw new Error(`${key}=${value} 不是合法端口段（形如 39100-39199，1024-65535）`);
    for (const [port, owner] of seen) {
      if (port >= lo && port <= hi) throw new Error(`端口 ${port}（${owner}）落在 ${key} 端口段内`);
    }
    for (const r of ranges) {
      if (lo <= r.hi && r.lo <= hi) throw new Error(`${key} 与 ${r.key} 端口段重叠`);
    }
    ranges.push({ key, lo, hi });
  }
}

// LIROAM_DATA_KEY_V1 / LIROAM_DATA_HASH_KEY（V1 只在还没有任何数据密钥版本时生成；轮换见 data-keys.mjs）：ICCID、交码内容等敏感字段的 AES-256-GCM 密钥与查重用 HMAC 密钥（liroam-common SensitiveCipher）
export const SECRET_KEYS = ['LIROAM_MYSQL_ROOT_PASSWORD', 'LIROAM_REDIS_PASSWORD', 'LILI_JWT_SECRET', 'LIROAM_DATA_KEY_V1', 'LIROAM_DATA_HASH_KEY'];

export function generateSecrets() {
  return {
    LIROAM_MYSQL_ROOT_PASSWORD: crypto.randomBytes(18).toString('base64url'),
    LIROAM_REDIS_PASSWORD: crypto.randomBytes(18).toString('base64url'),
    LILI_JWT_SECRET: crypto.randomBytes(32).toString('base64'),
    LIROAM_DATA_KEY_V1: crypto.randomBytes(32).toString('base64'),
    LIROAM_DATA_HASH_KEY: crypto.randomBytes(32).toString('base64'),
  };
}

// 仓根 pom 聚合上游与自研 modules；API 进程依赖 liroam-shell-bridge，必须从仓根构建
export function backendBuildArgs(modules) {
  return ['-B', '-q', '-pl', modules.map((m) => `shop/lilishop/${m}`).join(','), '-am', 'package', '-DskipTests'];
}

// 依赖覆盖与安全修复都锁在各前端的锁文件里，必须按锁冻结安装；只有没锁的前端才退回 npm install
export function frontendInstallCommand(files) {
  if (files.includes('pnpm-lock.yaml')) return ['pnpm', 'install', '--frozen-lockfile'];
  if (files.includes('yarn.lock')) return ['corepack', 'yarn@1.22.22', 'install', '--frozen-lockfile'];
  if (files.includes('package-lock.json')) return ['npm', 'ci', '--no-audit', '--no-fund'];
  return ['npm', 'install', '--no-audit', '--no-fund'];
}

// 回滚演练：后端 jar 取另一份已构建的 checkout（上一版），中间件、.env、进程登记仍用本仓；那份 checkout 自己构建，这里不建
export function backendCheckout(argv, rootDir) {
  const flag = argv.find((a) => a.startsWith('--backend-from='));
  if (!flag) return rootDir;
  const value = flag.slice('--backend-from='.length);
  if (!value) throw new Error('--backend-from 需要指向一份已构建后端的 checkout 目录');
  if (argv.includes('--build')) throw new Error('--backend-from 与 --build 不能同用：上一版 jar 在那份 checkout 里自行构建');
  return path.resolve(value);
}

// dir 相对仓根。kind：vue-cli = 上游 PC 三端（API 地址写 public/config.js，本机为 config.local.js，prefix 为接口路径前缀）；
// nuxt = 新买家站（API 地址经运行时配置环境变量注入）
export const FRONTENDS = [
  { name: 'manager-ui', app: 'manager', dir: 'shop/lilishop-ui/manager', kind: 'vue-cli', urlKey: 'managerUrl', apiKey: 'managerApiUrl', prefix: '/manager' },
  { name: 'seller-ui', app: 'seller', dir: 'shop/lilishop-ui/seller', kind: 'vue-cli', urlKey: 'sellerUrl', apiKey: 'managerApiUrl', prefix: '/store' },
  { name: 'buyer-ui', app: 'buyer', dir: 'shop/lilishop-ui/buyer', kind: 'vue-cli', urlKey: 'buyerPcUrl', apiKey: 'buyerApiUrl', prefix: '' },
  { name: 'buyer-web', app: 'buyer-web', dir: 'apps/buyer-web', kind: 'nuxt', urlKey: 'buyerWebUrl', apiKey: 'buyerApiUrl' },
];

// 生产前端地址只由部署变量注入（本机由 buildConfig 按 ports.env 推出同一组字段）；H5 不在本仓，可不填
const DEPLOY_UI_VARS = {
  buyerApiUrl: 'LIROAM_DEPLOY_BUYER_API_URL',
  managerApiUrl: 'LIROAM_DEPLOY_MANAGER_API_URL',
  buyerPcUrl: 'LIROAM_DEPLOY_BUYER_PC_URL',
};
const DEPLOY_UI_OPTIONAL_VARS = { uniappH5Url: 'LIROAM_DEPLOY_BUYER_H5_URL' };
const NOT_DEPLOYABLE = /^https?:\/\/(localhost|127\.|0\.0\.0\.0|\[::1\])|pickmall\.cn/i;

export function deployUiConfig(env) {
  const problems = [];
  const config = {};
  const take = (field, key, required) => {
    const value = String(env[key] || '').trim().replace(/\/+$/, '');
    if (!value) {
      if (required) problems.push(`${key} 未设置`);
    } else if (!/^https?:\/\//i.test(value) || NOT_DEPLOYABLE.test(value)) {
      problems.push(`${key}=${value} 不是可上线地址（须为 http(s) 生产域名，不能是本机或上游演示站）`);
    }
    config[field] = value;
  };
  for (const [field, key] of Object.entries(DEPLOY_UI_VARS)) take(field, key, true);
  for (const [field, key] of Object.entries(DEPLOY_UI_OPTIONAL_VARS)) take(field, key, false);
  if (problems.length) throw new Error(`前端部署地址有误：\n  ${problems.join('\n  ')}`);
  return config;
}

export function selectFrontends(argv, frontends) {
  const flag = argv.find((a) => a.startsWith('--ui='));
  if (!flag) return frontends.filter((f) => !f.optIn);
  const value = flag.slice('--ui='.length);
  if (value === 'none') return [];
  const wanted = value.split(',');
  for (const app of wanted) {
    if (!frontends.some((f) => f.app === app)) throw new Error(`未知前端 ${app}；可用：${frontends.map((f) => f.app).join(',')} 或 none`);
  }
  return frontends.filter((f) => wanted.includes(f.app));
}

export function ensureSecretsFile(secretsPath) {
  const existing = fs.existsSync(secretsPath) ? parseEnv(fs.readFileSync(secretsPath, 'utf8')) : {};
  const hasDataKey = dataKeyVersions(existing).length > 0;
  const missing = SECRET_KEYS.filter((key) => !existing[key] && !(key === 'LIROAM_DATA_KEY_V1' && hasDataKey));
  if (missing.length === 0) return { created: [], values: existing };
  const generated = generateSecrets();
  const lines = missing.map((key) => `${key}=${generated[key]}`);
  const prefix = fs.existsSync(secretsPath) ? '\n' : '# 本机开发口令，由 scripts/dev.mjs 生成；不入库\n';
  fs.appendFileSync(secretsPath, prefix + lines.join('\n') + '\n', { mode: 0o600 });
  return { created: missing, values: { ...existing, ...Object.fromEntries(missing.map((k) => [k, generated[k]])) } };
}

// 写进前端 config 的地址由浏览器访问；Windows 侧浏览器访问 WSL2 时，只有 localhost 会转发到 Java 的 IPv6 通配监听
export function buildConfig(env, host = 'localhost') {
  validatePorts(env);
  const url = (key) => `http://${host}:${env[key]}`;
  return {
    host,
    mysqlPort: Number(env.LIROAM_MYSQL_PORT),
    redisPort: Number(env.LIROAM_REDIS_PORT),
    managerApiUrl: url('LIROAM_MANAGER_API_PORT'),
    buyerApiUrl: url('LIROAM_BUYER_API_PORT'),
    buyerPcUrl: url('LIROAM_BUYER_UI_PORT'),
    sellerUrl: url('LIROAM_SELLER_UI_PORT'),
    managerUrl: url('LIROAM_MANAGER_UI_PORT'),
    buyerWebUrl: url('LIROAM_BUYER_WEB_PORT'),
  };
}

// 新买家站（apps/buyer-web）的 API 地址走 Nuxt 运行时配置（runtimeConfig.public.buyerApiUrl），不生成仓内配置文件
export function buyerWebEnv(config) {
  return { NUXT_PUBLIC_BUYER_API_URL: config.buyerApiUrl };
}

// 本机滑块素材由 manager-api 以静态目录对外：浏览器（后台「验证码资源」）与后端生成滑块都按 http 下载；
// /static/** 在 manager-api 的 ignored.urls 里免鉴权
const DEV_ASSETS_PATH = '/static';

export function devAssetsEnv(rootDir) {
  return {
    SPRING_WEB_RESOURCES_STATIC_LOCATIONS: `file:${rootDir}/deploy/dev-assets/`,
    SPRING_MVC_STATIC_PATH_PATTERN: `${DEV_ASSETS_PATH}/**`,
  };
}

// dev-seed.sql 里的本机值（部署地址、滑块素材地址）随端口登记变，由 dev.mjs 作为会话变量前置注入
export function devSeedVars(config) {
  return {
    liroam_buyer_pc: config.buyerPcUrl,
    liroam_buyer_api: config.buyerApiUrl,
    liroam_dev_assets: `${config.managerApiUrl}${DEV_ASSETS_PATH}`,
  };
}

export function sqlSetVars(vars) {
  return Object.entries(vars).map(([k, v]) => `SET @${k} := '${String(v).replace(/\\/g, '\\\\').replace(/'/g, "''")}';\n`).join('');
}

// worker（补偿扫描等定时任务）只在 manager-api 进程开（domain-design §5 H12）
export function backendEnv(env, config, { worker = false } = {}) {
  const mailEnv = Object.fromEntries(
    Object.entries(env).filter(([k, v]) => /^LIROAM_MAIL_/.test(k) && v !== undefined && v !== ''),
  );
  return {
    ...dataKeyEntries(env),
    ...mailEnv,
    LIROAM_DATA_HASH_KEY: env.LIROAM_DATA_HASH_KEY,
    LIROAM_WORKER_ENABLED: String(worker),
    SPRING_DATASOURCE_URL: `jdbc:mysql://127.0.0.1:${config.mysqlPort}/lilishop?useUnicode=true&characterEncoding=utf-8&useSSL=false&rewriteBatchedStatements=true&allowPublicKeyRetrieval=true&serverTimezone=Asia/Shanghai`,
    SPRING_DATASOURCE_USERNAME: 'root',
    SPRING_DATASOURCE_PASSWORD: env.LIROAM_MYSQL_ROOT_PASSWORD,
    SPRING_DATA_REDIS_HOST: '127.0.0.1',
    SPRING_DATA_REDIS_PORT: String(config.redisPort),
    SPRING_DATA_REDIS_PASSWORD: env.LIROAM_REDIS_PASSWORD,
    LILI_JWT_SECRET: env.LILI_JWT_SECRET,
  };
}

export function readSdkmanJava(rootDir) {
  const rcPath = path.join(rootDir, '.sdkmanrc');
  if (!fs.existsSync(rcPath)) return null;
  return parseEnv(fs.readFileSync(rcPath, 'utf8')).java || null;
}
