import assert from 'node:assert/strict';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { spawnSync } from 'node:child_process';
import { fileURLToPath } from 'node:url';
import test from 'node:test';

const script = path.join(path.dirname(fileURLToPath(import.meta.url)), 'integrate.mjs');

function git(cwd, ...args) {
  const r = spawnSync('git', ['-C', cwd, '-c', 'user.name=t', '-c', 'user.email=t@t', ...args], { encoding: 'utf8' });
  assert.equal(r.status, 0, `git ${args.join(' ')}: ${r.stderr}`);
  return r.stdout.trim();
}

function commit(cwd, file, text) {
  fs.writeFileSync(path.join(cwd, file), text);
  git(cwd, 'add', '-A');
  git(cwd, 'commit', '-qm', `改 ${file}`);
}

// 主检出（main）+ integration worktree + 一条从 integration 拉出的特性分支
function fixture() {
  const root = fs.mkdtempSync(path.join(os.tmpdir(), 'integrate-'));
  const main = path.join(root, 'repo');
  fs.mkdirSync(main);
  git(main, 'init', '-q', '-b', 'main');
  commit(main, 'a.txt', 'a');
  const integration = path.join(root, 'integration');
  git(main, 'worktree', 'add', '-q', '-b', 'integration', integration, 'main');
  const feature = path.join(root, 'feature');
  git(main, 'worktree', 'add', '-q', '-b', 'cursor/ws-x', feature, 'integration');
  return { main, integration, feature };
}

function integrate(fx, branch, extraEnv = {}) {
  const r = spawnSync(process.execPath, [script, branch], {
    cwd: fx.feature,
    env: { ...process.env, LIROAM_INTEGRATION_WORKTREE: fx.integration, ...extraEnv },
    encoding: 'utf8',
  });
  return { code: r.status, out: `${r.stdout}${r.stderr}` };
}

test('特性分支已基于 integration 头：快进成功，integration 头 = 分支头', () => {
  const fx = fixture();
  commit(fx.feature, 'b.txt', 'b');
  const r = integrate(fx, 'cursor/ws-x');
  assert.equal(r.code, 0, r.out);
  assert.equal(git(fx.integration, 'rev-parse', 'HEAD'), git(fx.feature, 'rev-parse', 'HEAD'));
});

test('integration 又前进了（分支没基于它）：拒绝、提示先 rebase，integration 头不动、不 reset', () => {
  const fx = fixture();
  commit(fx.feature, 'b.txt', 'b');
  commit(fx.integration, 'c.txt', 'c');
  const before = git(fx.integration, 'rev-parse', 'HEAD');
  const r = integrate(fx, 'cursor/ws-x');
  assert.notEqual(r.code, 0);
  assert.match(r.out, /git rebase integration/);
  assert.equal(git(fx.integration, 'rev-parse', 'HEAD'), before);
  assert.ok(fs.existsSync(path.join(fx.integration, 'c.txt')));
});

test('分支已经在 integration 里：什么都不做，退出 0', () => {
  const fx = fixture();
  const before = git(fx.integration, 'rev-parse', 'HEAD');
  const r = integrate(fx, 'cursor/ws-x');
  assert.equal(r.code, 0, r.out);
  assert.match(r.out, /已在 integration/);
  assert.equal(git(fx.integration, 'rev-parse', 'HEAD'), before);
});

test('integration worktree 有未提交的已跟踪改动：拒绝并保留改动', () => {
  const fx = fixture();
  commit(fx.feature, 'b.txt', 'b');
  fs.writeFileSync(path.join(fx.integration, 'a.txt'), 'dirty');
  const r = integrate(fx, 'cursor/ws-x');
  assert.notEqual(r.code, 0);
  assert.match(r.out, /未提交/);
  assert.equal(fs.readFileSync(path.join(fx.integration, 'a.txt'), 'utf8'), 'dirty');
});

test('integration worktree 不在 integration 分支上：拒绝', () => {
  const fx = fixture();
  commit(fx.feature, 'b.txt', 'b');
  git(fx.integration, 'checkout', '-q', '--detach');
  const r = integrate(fx, 'cursor/ws-x');
  assert.notEqual(r.code, 0);
  assert.match(r.out, /不在 integration 分支/);
});

test('分支不存在、或分支就是 integration：参数错误，退出 2', () => {
  const fx = fixture();
  assert.equal(integrate(fx, 'no-such-branch').code, 2);
  assert.equal(integrate(fx, 'integration').code, 2);
  assert.equal(spawnSync(process.execPath, [script], { cwd: fx.feature, env: { ...process.env, LIROAM_INTEGRATION_WORKTREE: fx.integration }, encoding: 'utf8' }).status, 2);
});
