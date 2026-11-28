#!/usr/bin/env node
// 生产部署：按部署变量写 PC 端运行时配置，覆盖构建产物里的 config.js（仓内 public/config.js 不含任何部署地址）。
// 用法：LIROAM_DEPLOY_BUYER_API_URL=… LIROAM_DEPLOY_MANAGER_API_URL=… LIROAM_DEPLOY_BUYER_PC_URL=… \
//       [LIROAM_DEPLOY_BUYER_H5_URL=…] node scripts/ui-config.mjs <buyer|seller|manager> <dist/config.js>
import fs from 'node:fs';

import { deployUiConfig, FRONTENDS } from './lib/config.mjs';
import { renderPcConfig } from '../shop/docker/scripts/dev-env-lib.mjs';

const [app, out] = process.argv.slice(2);
const pcApps = FRONTENDS.filter((f) => f.kind === 'vue-cli');
const frontend = pcApps.find((f) => f.app === app);

try {
  if (!frontend || !out) {
    throw new Error(`用法：node scripts/ui-config.mjs <${pcApps.map((f) => f.app).join('|')}> <输出的 config.js 路径>`);
  }
  fs.writeFileSync(out, renderPcConfig({ ...deployUiConfig(process.env), prefix: frontend.prefix }));
  console.log(`已写 ${out}（${app}）`);
} catch (e) {
  console.error(e.message);
  process.exit(1);
}
