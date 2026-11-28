import fs from 'node:fs';
import path from 'node:path';

// 集成测试库按槽位分开：同一槽位的重活串行、不同槽位的并发，所以任意时刻不会有两个 verify 共用同名库互删（含主检出）。
// 前缀须形如 liroam_it_xxx_（ItDatabase.prefix 校验）；调用方手设的前缀优先。
export function slotEnv(env, slot) {
  return env.LIROAM_IT_DB_PREFIX ? env : { ...env, LIROAM_IT_DB_PREFIX: `liroam_it_slot${slot}_` };
}

// worktree 里没有 .env：口令取主检出那份
export function heavyEnv(base, { mainSecrets, javaHome }) {
  const env = { ...base };
  if (!env.LIROAM_MYSQL_ROOT_PASSWORD && mainSecrets.LIROAM_MYSQL_ROOT_PASSWORD) {
    env.LIROAM_MYSQL_ROOT_PASSWORD = mainSecrets.LIROAM_MYSQL_ROOT_PASSWORD;
  }
  if (javaHome) {
    env.JAVA_HOME = javaHome;
    env.PATH = `${javaHome}/bin:${base.PATH ?? ''}`;
  }
  return env;
}

export function availableMemGb(meminfo = fs.readFileSync('/proc/meminfo', 'utf8')) {
  const kb = Number(/^MemAvailable:\s+(\d+)/m.exec(meminfo)?.[1]);
  return Number.isFinite(kb) ? kb / 1024 / 1024 : Infinity;
}

// 按命令估一个任务的内存预留（GB）：整仓 verify 进程树峰值实测约 4.4G（mvn + 多个测试 fork），受影响模块测试约 0.8G 起、按 1.5G 留（2026-11-28 实测，见 project-context §6）
export function reserveGb(command, env = process.env) {
  if (env.LIROAM_HEAVY_RESERVE_GB !== undefined && env.LIROAM_HEAVY_RESERVE_GB !== '') return Number(env.LIROAM_HEAVY_RESERVE_GB);
  return command.includes('verify') || command.includes('-Pupstream-tests') || command.includes('package') ? 4.5 : 1.5;
}

// 可用内存扣掉本任务预留后仍须保留余量，才放行
export function admits(availGb, minGb, reserve) {
  return availGb >= minGb + reserve;
}

function listFiles(dir) {
  if (!fs.existsSync(dir)) return [];
  return fs.readdirSync(dir, { recursive: true, withFileTypes: true }).filter((e) => e.isFile()).map((e) => path.relative(dir, path.join(e.parentPath, e.name)));
}

// 迁移改名后，target/classes 里的旧名文件不会被 mvn 清掉，Flyway 会把新旧两份都当迁移（Duplicate column）。
// 跑 mvn 前把 target/classes/db/migration 里源码已不存在的 V*/R__* 删掉；target 是构建产物，删了会重新生成。
export function removeStaleMigrations(root) {
  const removed = [];
  const modulesDir = path.join(root, 'modules');
  if (!fs.existsSync(modulesDir)) return removed;
  for (const mod of fs.readdirSync(modulesDir)) {
    const src = path.join(modulesDir, mod, 'src/main/resources/db/migration');
    const out = path.join(modulesDir, mod, 'target/classes/db/migration');
    if (!fs.existsSync(src)) continue;
    const kept = new Set(listFiles(src));
    for (const rel of listFiles(out)) {
      if (!/^(V|R__)/.test(path.basename(rel)) || kept.has(rel)) continue;
      fs.rmSync(path.join(out, rel));
      removed.push(path.join(modulesDir, mod, 'target/classes/db/migration', rel));
    }
  }
  return removed;
}
