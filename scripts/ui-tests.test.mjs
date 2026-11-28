import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import test from 'node:test';

// 老 PC 前端（shop/lilishop-ui/*）的单测 tests/*.test.cjs 要进 CI 与仓根验证命令，不能只靠各自目录手跑。
const repoRoot = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const uiRoot = path.join(repoRoot, 'shop/lilishop-ui');
const read = (rel) => fs.readFileSync(path.join(repoRoot, rel), 'utf8');

const appsWithTests = fs.readdirSync(uiRoot).filter((app) => {
  const dir = path.join(uiRoot, app, 'tests');
  return fs.existsSync(dir) && fs.readdirSync(dir).some((f) => f.endsWith('.test.cjs'));
}).sort();

test('有单测的 PC 前端都在 CI 里装依赖并跑 node --test', () => {
  const ci = read('.github/workflows/ci.yml');
  const job = ci.match(/\n {2}pc-ui:\n([\s\S]*?)(?=\n {2}[a-z][\w-]*:\n|$)/);
  assert.ok(job, 'ci.yml 缺 pc-ui 作业');
  const matrix = job[1].match(/app: \[([^\]]*)\]/);
  assert.ok(matrix, 'pc-ui 作业缺 app 矩阵');
  assert.deepEqual(matrix[1].split(',').map((s) => s.trim()).sort(), appsWithTests);
  assert.match(job[1], /pnpm install --frozen-lockfile/);
  assert.match(job[1], /node --test tests\/\*\.test\.cjs/);
});

test('仓根验证命令含 PC 前端单测', () => {
  assert.ok(appsWithTests.includes('buyer') && appsWithTests.includes('manager'));
  for (const doc of ['AGENTS.md', 'README.md']) {
    assert.match(read(doc), /node --test 'shop\/lilishop-ui\/\*\/tests\/\*\.test\.cjs'/, doc);
  }
});
