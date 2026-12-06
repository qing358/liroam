import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import test from 'node:test';

import {
  ACR_REPO,
  ALL_COMPONENTS,
  DEFAULT_COMPONENTS,
  DEFAULT_PROD_URLS,
  buildReleasePlan,
  formatImageTag,
  normalizeVersion,
  parseReleaseArgs,
} from './lib/docker-release.mjs';

const repoRoot = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');

test('ACR 单仓库固定为 registry.cn-hangzhou.aliyuncs.com/qing358/liroam，tag 按 <component>-<version> 区分', () => {
  assert.equal(ACR_REPO, 'registry.cn-hangzhou.aliyuncs.com/qing358/liroam');
  assert.equal(normalizeVersion('v0.1.0'), 'v0.1.0');
  assert.equal(normalizeVersion('0.1.0'), 'v0.1.0');
  assert.throws(() => normalizeVersion(''), /版本号/);
  assert.throws(() => normalizeVersion('latest tag!'), /版本号/);

  assert.equal(
    formatImageTag('buyer-web', 'v0.1.0'),
    'registry.cn-hangzhou.aliyuncs.com/qing358/liroam:buyer-web-v0.1.0',
  );
  assert.equal(
    formatImageTag('buyer-api', '0.1.0'),
    'registry.cn-hangzhou.aliyuncs.com/qing358/liroam:buyer-api-v0.1.0',
  );
  assert.equal(
    formatImageTag('manager-api', 'v0.1.0'),
    'registry.cn-hangzhou.aliyuncs.com/qing358/liroam:manager-api-v0.1.0',
  );
  assert.equal(
    formatImageTag('manager-ui', 'v0.1.0'),
    'registry.cn-hangzhou.aliyuncs.com/qing358/liroam:manager-ui-v0.1.0',
  );
});

test('默认构建核心四组件，亦支持按需指定 seller-api / seller-ui / buyer-ui', () => {
  assert.deepEqual(DEFAULT_COMPONENTS, ['buyer-api', 'manager-api', 'buyer-web', 'manager-ui']);
  assert.ok(ALL_COMPONENTS.includes('seller-api'));
  assert.ok(ALL_COMPONENTS.includes('seller-ui'));
  assert.ok(ALL_COMPONENTS.includes('buyer-ui'));

  const parsedDefault = parseReleaseArgs(['build', '--version=v0.1.0']);
  assert.equal(parsedDefault.action, 'build');
  assert.equal(parsedDefault.version, 'v0.1.0');
  assert.deepEqual(parsedDefault.components, DEFAULT_COMPONENTS);

  const parsedCustom = parseReleaseArgs(['push', '--version=0.1.0', '--components=buyer-web,seller-ui', '--dry-run']);
  assert.equal(parsedCustom.action, 'push');
  assert.equal(parsedCustom.version, 'v0.1.0');
  assert.equal(parsedCustom.dryRun, true);
  assert.deepEqual(parsedCustom.components, ['buyer-web', 'seller-ui']);

  assert.throws(() => parseReleaseArgs(['build', '--components=unknown-comp']), /未知组件/);
});

test('生产默认主站 canonical URL 为根域名 https://mymanyou.com（www 重定向至根域名）', () => {
  assert.equal(DEFAULT_PROD_URLS.siteUrl, 'https://mymanyou.com');
  assert.equal(DEFAULT_PROD_URLS.buyerApiUrl, 'https://api.mymanyou.com');
  assert.equal(DEFAULT_PROD_URLS.managerApiUrl, 'https://api.mymanyou.com');
  assert.equal(DEFAULT_PROD_URLS.adminUrl, 'https://admin.mymanyou.com');

  const plan = buildReleasePlan({
    version: 'v0.1.0',
    components: ['buyer-api', 'manager-api', 'buyer-web', 'manager-ui'],
    push: true,
  });
  assert.equal(plan.images.length, 4);
  assert.deepEqual(
    plan.images.map((i) => i.tag),
    [
      'registry.cn-hangzhou.aliyuncs.com/qing358/liroam:buyer-api-v0.1.0',
      'registry.cn-hangzhou.aliyuncs.com/qing358/liroam:manager-api-v0.1.0',
      'registry.cn-hangzhou.aliyuncs.com/qing358/liroam:buyer-web-v0.1.0',
      'registry.cn-hangzhou.aliyuncs.com/qing358/liroam:manager-ui-v0.1.0',
    ],
  );
  const buyerWebStep = plan.images.find((i) => i.component === 'buyer-web');
  assert.equal(buyerWebStep.buildEnv.NUXT_SITE_URL, 'https://mymanyou.com');
  assert.equal(buyerWebStep.buildEnv.NUXT_PUBLIC_BUYER_API_URL, 'https://api.mymanyou.com');
});

test('deploy/docker 下的 Dockerfile、compose.prod.yaml 与宝塔反代模板均已就位且对齐根域名 mymanyou.com', () => {
  for (const rel of [
    'deploy/docker/backend.Dockerfile',
    'deploy/docker/buyer-web.Dockerfile',
    'deploy/docker/pc-ui.Dockerfile',
    'deploy/docker/pc-ui-nginx.conf',
    'deploy/compose.prod.yaml',
    'deploy/baota-nginx.conf',
  ]) {
    assert.ok(fs.existsSync(path.join(repoRoot, rel)), `缺少 ${rel}`);
  }
  const prodCompose = fs.readFileSync(path.join(repoRoot, 'deploy/compose.prod.yaml'), 'utf8');
  assert.match(prodCompose, /registry\.cn-hangzhou\.aliyuncs\.com\/qing358\/liroam:buyer-web-\$\{LIROAM_BUYER_WEB_VERSION:-\$\{LIROAM_IMAGE_VERSION:-v0\.1\.0\}\}/);
  assert.match(prodCompose, /registry\.cn-hangzhou\.aliyuncs\.com\/qing358\/liroam:buyer-api-\$\{LIROAM_BUYER_API_VERSION:-\$\{LIROAM_IMAGE_VERSION:-v0\.1\.0\}\}/);
  assert.match(prodCompose, /registry\.cn-hangzhou\.aliyuncs\.com\/qing358\/liroam:manager-api-\$\{LIROAM_MANAGER_API_VERSION:-\$\{LIROAM_IMAGE_VERSION:-v0\.1\.0\}\}/);
  assert.match(prodCompose, /registry\.cn-hangzhou\.aliyuncs\.com\/qing358\/liroam:manager-ui-\$\{LIROAM_MANAGER_UI_VERSION:-\$\{LIROAM_IMAGE_VERSION:-v0\.1\.0\}\}/);
  assert.match(prodCompose, /\/www\/liroam\/certs:\/www\/liroam\/certs:ro/);
  assert.match(prodCompose, /NUXT_SITE_URL:\s*\$\{NUXT_SITE_URL:-https:\/\/mymanyou\.com\}/);

  const baotaConf = fs.readFileSync(path.join(repoRoot, 'deploy/baota-nginx.conf'), 'utf8');
  assert.match(baotaConf, /server_name\s+mymanyou\.com/);
  assert.match(baotaConf, /127\.0\.0\.1:39010/);
  assert.match(baotaConf, /127\.0\.0\.1:39888/);
  assert.match(baotaConf, /127\.0\.0\.1:39887/);
  assert.match(baotaConf, /127\.0\.0\.1:39003/);
});
