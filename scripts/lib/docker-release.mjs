// 阿里云 ACR 单仓库多组件镜像构建与推送编排（registry.cn-hangzhou.aliyuncs.com/qing358/liroam:<component>-<version>）

export const ACR_REPO = 'registry.cn-hangzhou.aliyuncs.com/qing358/liroam';

// 生产主站：www.mymanyou.com 已在宝塔面板 301 重定向到根域名 mymanyou.com
export const DEFAULT_PROD_URLS = {
  siteUrl: 'https://mymanyou.com',
  buyerApiUrl: 'https://api.mymanyou.com',
  managerApiUrl: 'https://api.mymanyou.com',
  adminUrl: 'https://admin.mymanyou.com',
};

export const COMPONENT_SPECS = {
  'buyer-api': {
    kind: 'backend',
    module: 'buyer-api',
    jarGlob: 'shop/lilishop/buyer-api/target/buyer-api-*.jar',
    dockerfile: 'deploy/docker/backend.Dockerfile',
    defaultPort: 39888,
  },
  'manager-api': {
    kind: 'backend',
    module: 'manager-api',
    jarGlob: 'shop/lilishop/manager-api/target/manager-api-*.jar',
    dockerfile: 'deploy/docker/backend.Dockerfile',
    defaultPort: 39887,
  },
  'seller-api': {
    kind: 'backend',
    module: 'seller-api',
    jarGlob: 'shop/lilishop/seller-api/target/seller-api-*.jar',
    dockerfile: 'deploy/docker/backend.Dockerfile',
    defaultPort: 39889,
  },
  'buyer-web': {
    kind: 'nuxt',
    dir: 'apps/buyer-web',
    dockerfile: 'deploy/docker/buyer-web.Dockerfile',
    defaultPort: 39010,
  },
  'manager-ui': {
    kind: 'pc-ui',
    app: 'manager',
    dir: 'shop/lilishop-ui/manager',
    distDir: 'shop/lilishop-ui/manager/dist',
    dockerfile: 'deploy/docker/pc-ui.Dockerfile',
    defaultPort: 39003,
  },
  'seller-ui': {
    kind: 'pc-ui',
    app: 'seller',
    dir: 'shop/lilishop-ui/seller',
    distDir: 'shop/lilishop-ui/seller/dist',
    dockerfile: 'deploy/docker/pc-ui.Dockerfile',
    defaultPort: 39002,
  },
  'buyer-ui': {
    kind: 'pc-ui',
    app: 'buyer',
    dir: 'shop/lilishop-ui/buyer',
    distDir: 'shop/lilishop-ui/buyer/dist',
    dockerfile: 'deploy/docker/pc-ui.Dockerfile',
    defaultPort: 39000,
  },
};

export const DEFAULT_COMPONENTS = ['buyer-api', 'manager-api', 'buyer-web', 'manager-ui'];
export const ALL_COMPONENTS = Object.keys(COMPONENT_SPECS);

export function normalizeVersion(raw) {
  const trimmed = String(raw || '').trim();
  if (!trimmed) throw new Error('缺少版本号（如 v0.1.0）');
  const withPrefix = trimmed.startsWith('v') ? trimmed : `v${trimmed}`;
  if (!/^v\d+\.\d+\.\d+(?:-[0-9A-Za-z.-]+)?$/.test(withPrefix)) {
    throw new Error(`非法版本号 ${raw}：须形如 v0.1.0 或 v0.1.0-rc1`);
  }
  return withPrefix;
}

export function formatImageTag(component, version, repo = ACR_REPO) {
  if (!COMPONENT_SPECS[component]) {
    throw new Error(`未知组件 ${component}；可用：${ALL_COMPONENTS.join(', ')}`);
  }
  return `${repo}:${component}-${normalizeVersion(version)}`;
}

export function parseReleaseArgs(argv, env = {}) {
  let action = null;
  let rawVersion = env.LIROAM_IMAGE_VERSION || 'v0.1.0';
  let rawComponents = null;
  let dryRun = false;
  let skipBuildArtifacts = false;
  let pushFlag = false;

  for (let i = 0; i < argv.length; i += 1) {
    const arg = argv[i];
    if (arg === '--version' && i + 1 < argv.length) {
      i += 1;
      rawVersion = argv[i];
    } else if (arg.startsWith('--version=')) {
      rawVersion = arg.slice('--version='.length);
    } else if (arg === '--components' && i + 1 < argv.length) {
      i += 1;
      rawComponents = argv[i];
    } else if (arg.startsWith('--components=')) {
      rawComponents = arg.slice('--components='.length);
    } else if (arg === '--dry-run') {
      dryRun = true;
    } else if (arg === '--skip-artifact-build') {
      skipBuildArtifacts = true;
    } else if (arg === '--push') {
      pushFlag = true;
    } else if (!arg.startsWith('--') && !action) {
      action = arg === 'release' ? 'push' : arg;
    }
  }

  if (!action) {
    action = pushFlag ? 'push' : 'build';
  } else if (pushFlag && action === 'build') {
    action = 'push';
  }
  if (!['build', 'push', 'plan'].includes(action)) {
    throw new Error(`未知子命令 ${action}；可用：build | push | release | plan`);
  }
  const version = normalizeVersion(rawVersion);

  const components = rawComponents
    ? rawComponents.split(',').map((s) => s.trim()).filter(Boolean)
    : [...DEFAULT_COMPONENTS];
  for (const c of components) {
    if (!COMPONENT_SPECS[c]) {
      throw new Error(`未知组件 ${c}；可用：${ALL_COMPONENTS.join(', ')}`);
    }
  }

  return {
    action,
    version,
    components,
    dryRun: dryRun || action === 'plan',
    skipBuildArtifacts,
    urls: {
      siteUrl: env.NUXT_SITE_URL || DEFAULT_PROD_URLS.siteUrl,
      buyerApiUrl: env.LIROAM_DEPLOY_BUYER_API_URL || DEFAULT_PROD_URLS.buyerApiUrl,
      managerApiUrl: env.LIROAM_DEPLOY_MANAGER_API_URL || DEFAULT_PROD_URLS.managerApiUrl,
      adminUrl: env.LIROAM_DEPLOY_ADMIN_URL || DEFAULT_PROD_URLS.adminUrl,
    },
  };
}

export function buildReleasePlan({ version, components = DEFAULT_COMPONENTS, urls = DEFAULT_PROD_URLS, push = false }) {
  const normVer = normalizeVersion(version);
  const images = components.map((component) => {
    const spec = COMPONENT_SPECS[component];
    const tag = formatImageTag(component, normVer);
    const buildEnv = spec.kind === 'nuxt'
      ? {
          NUXT_SITE_URL: urls.siteUrl,
          NUXT_PUBLIC_BUYER_API_URL: urls.buyerApiUrl,
        }
      : spec.kind === 'pc-ui'
        ? {
            LIROAM_DEPLOY_BUYER_API_URL: urls.buyerApiUrl,
            LIROAM_DEPLOY_MANAGER_API_URL: urls.managerApiUrl,
            LIROAM_DEPLOY_BUYER_PC_URL: urls.siteUrl,
          }
        : {};
    return {
      component,
      kind: spec.kind,
      tag,
      dockerfile: spec.dockerfile,
      defaultPort: spec.defaultPort,
      buildEnv,
      push,
    };
  });
  return { repo: ACR_REPO, version: normVer, urls, images };
}
