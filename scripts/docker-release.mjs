#!/usr/bin/env node
// 构建并推送到阿里云 ACR 单仓库 registry.cn-hangzhou.aliyuncs.com/qing358/liroam:<component>-<version>
// 用法：node scripts/docker-release.mjs [build|push|plan] [--version=v0.1.0] [--components=buyer-api,manager-api,buyer-web,manager-ui] [--dry-run] [--skip-artifact-build]

import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { spawnSync } from 'node:child_process';
import { fileURLToPath } from 'node:url';

import { backendBuildArgs, readSdkmanJava } from './lib/config.mjs';
import { buildReleasePlan, COMPONENT_SPECS, parseReleaseArgs } from './lib/docker-release.mjs';

const rootDir = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');

function run(cmd, args, { cwd = rootDir, env = {}, dryRun = false } = {}) {
  const display = [cmd, ...args].join(' ');
  console.log(`$ ${display}`);
  if (dryRun) return;
  const res = spawnSync(cmd, args, { cwd, env: { ...process.env, ...env }, stdio: 'inherit' });
  if (res.status !== 0) throw new Error(`命令失败（退出码 ${res.status}）：${display}`);
}

function resolveJavaHome() {
  const fromEnv = process.env.LIROAM_JAVA_HOME;
  const version = readSdkmanJava(rootDir);
  const candidates = [fromEnv, version && path.join(os.homedir(), '.sdkman/candidates/java', version)].filter(Boolean);
  for (const home of candidates) {
    if (fs.existsSync(path.join(home, 'bin/java'))) return home;
  }
  return process.env.JAVA_HOME || '';
}

function findBackendJar(moduleName) {
  const targetDir = path.join(rootDir, 'shop/lilishop', moduleName, 'target');
  if (!fs.existsSync(targetDir)) return `shop/lilishop/${moduleName}/target/${moduleName}-5.0.2.jar`;
  const jar = fs.readdirSync(targetDir).find((f) => f.startsWith(`${moduleName}-`) && f.endsWith('.jar') && !f.endsWith('-sources.jar'));
  return jar ? `shop/lilishop/${moduleName}/target/${jar}` : `shop/lilishop/${moduleName}/target/${moduleName}-5.0.2.jar`;
}

function main() {
  const opts = parseReleaseArgs(process.argv.slice(2), process.env);
  const plan = buildReleasePlan({
    version: opts.version,
    components: opts.components,
    urls: opts.urls,
    push: opts.action === 'push',
  });

  console.log(`=== Liroam ACR 镜像发布计划 (${plan.version}) ===`);
  console.log(`仓库：${plan.repo}`);
  console.log(`主站：${plan.urls.siteUrl} | API：${plan.urls.buyerApiUrl} | 管理端：${plan.urls.adminUrl}`);
  for (const img of plan.images) {
    console.log(`- [${img.component}] -> ${img.tag} (${img.dockerfile})`);
  }

  const backends = opts.components.filter((c) => COMPONENT_SPECS[c].kind === 'backend').map((c) => COMPONENT_SPECS[c].module);
  if (!opts.skipBuildArtifacts && backends.length > 0) {
    const javaHome = resolveJavaHome();
    run('node', ['scripts/heavy.mjs', 'mvn', ...backendBuildArgs(backends)], {
      env: javaHome ? { JAVA_HOME: javaHome, PATH: `${path.join(javaHome, 'bin')}:${process.env.PATH}` } : {},
      dryRun: opts.dryRun,
    });
  }

  for (const img of plan.images) {
    const spec = COMPONENT_SPECS[img.component];
    if (!opts.skipBuildArtifacts && spec.kind === 'nuxt') {
      run('node', ['../../scripts/heavy.mjs', 'npm', 'run', 'build'], {
        cwd: path.join(rootDir, spec.dir),
        env: img.buildEnv,
        dryRun: opts.dryRun,
      });
    }
    if (!opts.skipBuildArtifacts && spec.kind === 'pc-ui') {
      run('node', ['../../../scripts/heavy.mjs', 'npm', 'run', 'build'], {
        cwd: path.join(rootDir, spec.dir),
        env: img.buildEnv,
        dryRun: opts.dryRun,
      });
      run('node', ['scripts/ui-config.mjs', spec.app, `${spec.distDir}/config.js`], {
        env: img.buildEnv,
        dryRun: opts.dryRun,
      });
    }

    const buildArgs = ['build', '-f', img.dockerfile, '-t', img.tag];
    if (spec.kind === 'backend') {
      buildArgs.push('--build-arg', `JAR_FILE=${findBackendJar(spec.module)}`, '--build-arg', `SERVER_PORT=${spec.defaultPort}`);
    } else if (spec.kind === 'pc-ui') {
      buildArgs.push('--build-arg', `DIST_DIR=${spec.distDir}`);
    }
    buildArgs.push('.');
    run('docker', buildArgs, { dryRun: opts.dryRun });

    if (img.push) {
      run('docker', ['push', img.tag], { dryRun: opts.dryRun });
    }
  }
}

try {
  main();
} catch (err) {
  console.error(`失败：${err.message}`);
  process.exit(1);
}
