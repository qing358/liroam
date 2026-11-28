import assert from 'node:assert/strict';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { spawn } from 'node:child_process';
import { fileURLToPath } from 'node:url';
import test from 'node:test';

import { admits, heavyEnv, removeStaleMigrations, reserveGb, slotEnv } from './lib/heavy.mjs';

const heavy = path.join(path.dirname(fileURLToPath(import.meta.url)), 'heavy.mjs');

function run(args, env) {
  return new Promise((resolve) => {
    const child = spawn(process.execPath, [heavy, ...args], { env: { ...process.env, ...env }, stdio: ['ignore', 'pipe', 'pipe'] });
    let out = '';
    child.stdout.on('data', (d) => { out += d; });
    child.stderr.on('data', (d) => { out += d; });
    child.on('close', (code) => resolve({ code, out }));
  });
}

function queueEnv(dir, extra = {}) {
  return { LIROAM_HEAVY_LOCK_DIR: dir, LIROAM_HEAVY_POLL_MS: '50', LIROAM_HEAVY_MIN_MEM_GB: '0', LIROAM_HEAVY_RESERVE_GB: '0', LIROAM_HEAVY_RAMP_MS: '0', ...extra };
}

test('LIROAM_HEAVY_SLOTS=2 时同时最多 2 个重活在跑，第 3 个排队等槽位，全部最终完成', async () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'heavy-'));
  const log = path.join(dir, 'events.log');
  const job = `echo start >> ${log}; sleep 0.6; echo end >> ${log}`;
  const results = await Promise.all([1, 2, 3, 4].map(() => run(['sh', '-c', job], queueEnv(dir, { LIROAM_HEAVY_SLOTS: '2' }))));
  assert.deepEqual(results.map((r) => r.code), [0, 0, 0, 0]);
  let running = 0;
  let peak = 0;
  for (const event of fs.readFileSync(log, 'utf8').trim().split('\n')) {
    running += event === 'start' ? 1 : -1;
    peak = Math.max(peak, running);
  }
  assert.equal(peak, 2);
  assert.ok(results.some((r) => r.out.includes('排队')));
});

test('默认上限 8 个槽位，内存充裕时不被固定 4 个卡住', async () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'heavy-'));
  const log = path.join(dir, 'events.log');
  const job = `echo start >> ${log}; sleep 1.2; echo end >> ${log}`;
  const results = await Promise.all(Array.from({ length: 10 }, () => run(['sh', '-c', job], queueEnv(dir))));
  assert.deepEqual(results.map((r) => r.code), Array(10).fill(0));
  let running = 0;
  let peak = 0;
  for (const event of fs.readFileSync(log, 'utf8').trim().split('\n')) {
    running += event === 'start' ? 1 : -1;
    peak = Math.max(peak, running);
  }
  assert.ok(peak > 4 && peak <= 8, `峰值并发 ${peak}`);
});

test('按内存放行：可用内存不够「余量 + 本任务预估」就等，整仓 verify 比受影响模块测试预留更多', () => {
  assert.equal(admits(10, 5, 2.5), true);
  assert.equal(admits(7.4, 5, 2.5), false);
  assert.equal(admits(7.5, 5, 2.5), true);
  assert.ok(reserveGb(['mvn', '-B', '-pl', 'a', '-am', 'verify'], {}) > reserveGb(['mvn', '-B', '-pl', 'a', '-am', 'test', '-Dtest=X'], {}));
  assert.ok(reserveGb(['mvn', 'test'], {}) > 0);
  assert.equal(reserveGb(['mvn', 'verify'], { LIROAM_HEAVY_RESERVE_GB: '1.5' }), 1.5);
});

test('预留内存不够时不开跑，等待并提示', async () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'heavy-'));
  const child = spawn(process.execPath, [heavy, 'sh', '-c', `touch ${dir}/ran`], {
    env: { ...process.env, ...queueEnv(dir, { LIROAM_HEAVY_RESERVE_GB: '100000' }) }, stdio: ['ignore', 'pipe', 'pipe'],
  });
  let out = '';
  child.stdout.on('data', (d) => { out += d; });
  child.stderr.on('data', (d) => { out += d; });
  await new Promise((r) => setTimeout(r, 400));
  child.kill('SIGTERM');
  await new Promise((r) => child.on('close', r));
  assert.ok(!fs.existsSync(path.join(dir, 'ran')));
  assert.match(out, /可用内存/);
});

// 起点时间戳在子进程里取，满载时 sh 启动会抖几百毫秒；窗口放大、判定只取一半，仍明显区别于无爬坡（接近 0）。
test('放行间隔：爬坡窗口内后到的任务等前一个放行满窗口再开', async () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'heavy-'));
  const log = path.join(dir, 'starts.log');
  const job = `date +%s%3N >> ${log}; sleep 0.3`;
  await Promise.all([1, 2, 3].map(() => run(['sh', '-c', job], queueEnv(dir, { LIROAM_HEAVY_RAMP_MS: '2000' }))));
  const starts = fs.readFileSync(log, 'utf8').trim().split('\n').map(Number).sort((a, b) => a - b);
  assert.equal(starts.length, 3);
  assert.ok(starts[1] - starts[0] >= 1000 && starts[2] - starts[1] >= 1000, `启动间隔 ${starts.map((s) => s - starts[0])}`);
});

test('放行间隔：多个等待者同时轮询也不会在同一时刻一起放行', async () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'heavy-'));
  const log = path.join(dir, 'starts.log');
  const job = `date +%s%3N >> ${log}; sleep 0.2`;
  await Promise.all([1, 2, 3, 4, 5, 6].map(() => run(['sh', '-c', job], queueEnv(dir, { LIROAM_HEAVY_RAMP_MS: '600', LIROAM_HEAVY_POLL_MS: '5' }))));
  const starts = fs.readFileSync(log, 'utf8').trim().split('\n').map(Number).sort((a, b) => a - b);
  const gaps = starts.slice(1).map((t, i) => t - starts[i]);
  assert.ok(gaps.every((g) => g >= 300), `启动间隔 ${gaps}`);
});

test('槽位数可配；命令退出码原样透传', async () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'heavy-'));
  assert.equal((await run(['sh', '-c', 'exit 3'], queueEnv(dir, { LIROAM_HEAVY_SLOTS: '1' }))).code, 3);
  assert.equal((await run(['--', 'true'], queueEnv(dir))).code, 0);
});

test('没给命令时报用法并失败', async () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'heavy-'));
  const r = await run([], queueEnv(dir));
  assert.notEqual(r.code, 0);
  assert.match(r.out, /用法/);
});

test('可用内存低于门槛时不开跑，等待并提示', async () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'heavy-'));
  const child = spawn(process.execPath, [heavy, 'sh', '-c', `touch ${dir}/ran`], {
    env: { ...process.env, ...queueEnv(dir, { LIROAM_HEAVY_MIN_MEM_GB: '100000' }) }, stdio: ['ignore', 'pipe', 'pipe'],
  });
  let out = '';
  child.stdout.on('data', (d) => { out += d; });
  child.stderr.on('data', (d) => { out += d; });
  await new Promise((r) => setTimeout(r, 400));
  child.kill('SIGTERM');
  await new Promise((r) => child.on('close', r));
  assert.ok(!fs.existsSync(path.join(dir, 'ran')));
  assert.match(out, /可用内存/);
});

test('heavyEnv：补主检出口令与 JDK；已设的口令不覆盖；不设库前缀（库前缀按槽位设，见 slotEnv）', () => {
  const base = { PATH: '/usr/bin' };
  const env = heavyEnv(base, { mainSecrets: { LIROAM_MYSQL_ROOT_PASSWORD: 'pw' }, javaHome: '/jdk21' });
  assert.equal(env.LIROAM_MYSQL_ROOT_PASSWORD, 'pw');
  assert.equal(env.JAVA_HOME, '/jdk21');
  assert.equal(env.PATH, '/jdk21/bin:/usr/bin');
  assert.ok(!('LIROAM_IT_DB_PREFIX' in env));
  assert.ok(!('JAVA_HOME' in heavyEnv(base, { mainSecrets: {}, javaHome: null })));
  assert.equal(heavyEnv({ ...base, LIROAM_MYSQL_ROOT_PASSWORD: 'mine' }, { mainSecrets: { LIROAM_MYSQL_ROOT_PASSWORD: 'pw' }, javaHome: null }).LIROAM_MYSQL_ROOT_PASSWORD, 'mine');
});

test('slotEnv：未手设库前缀时按槽位设前缀，不同槽位互不共库；手设的优先', () => {
  assert.equal(slotEnv({}, 1).LIROAM_IT_DB_PREFIX, 'liroam_it_slot1_');
  assert.equal(slotEnv({}, 2).LIROAM_IT_DB_PREFIX, 'liroam_it_slot2_');
  assert.equal(slotEnv({ LIROAM_IT_DB_PREFIX: 'liroam_it_mine_' }, 1).LIROAM_IT_DB_PREFIX, 'liroam_it_mine_');
});

test('经 heavy 跑的命令拿到槽位库前缀', async () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'heavy-'));
  const out = path.join(dir, 'prefix');
  const r = await run(['sh', '-c', `printf %s "$LIROAM_IT_DB_PREFIX" > ${out}`], queueEnv(dir, { LIROAM_IT_DB_PREFIX: '' }));
  assert.equal(r.code, 0);
  assert.match(fs.readFileSync(out, 'utf8'), /^liroam_it_slot[1-8]_$/);
});

test('迁移改名后 target/classes 里的旧名残留被清掉，源码里仍有的、非迁移文件保留', () => {
  const root = fs.mkdtempSync(path.join(os.tmpdir(), 'stale-'));
  const mod = path.join(root, 'modules', 'liroam-schema');
  const src = path.join(mod, 'src/main/resources/db/migration/liroam');
  const out = path.join(mod, 'target/classes/db/migration/liroam');
  fs.mkdirSync(src, { recursive: true });
  fs.mkdirSync(out, { recursive: true });
  fs.writeFileSync(path.join(src, 'V202611290300__new_name.sql'), 'x');
  fs.writeFileSync(path.join(src, 'R__menus.sql'), 'x');
  for (const f of ['V202611290300__new_name.sql', 'V202611290100__old_name.sql', 'R__menus.sql', 'R__gone.sql', 'README.txt']) fs.writeFileSync(path.join(out, f), 'x');
  const removed = removeStaleMigrations(root);
  assert.deepEqual(fs.readdirSync(out).sort(), ['README.txt', 'R__menus.sql', 'V202611290300__new_name.sql']);
  assert.equal(removed.length, 2);
});

test('没有 modules 或 target 时清理不报错', () => {
  const root = fs.mkdtempSync(path.join(os.tmpdir(), 'stale-'));
  assert.deepEqual(removeStaleMigrations(root), []);
  fs.mkdirSync(path.join(root, 'modules/m/src/main/resources/db/migration'), { recursive: true });
  assert.deepEqual(removeStaleMigrations(root), []);
});
