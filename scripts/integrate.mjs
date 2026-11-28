#!/usr/bin/env node
// 合入 integration 的唯一入口：只做「分支头已基于 integration 头」的祖先检查 + git merge --ff-only。
// 任何一步不满足就报错退出，绝不 reset / checkout / 强推，不动别的流已合入的提交。
// 用法：node scripts/integrate.mjs <本流分支>   （在本流 worktree 里执行，先 git rebase integration）
// 可调：LIROAM_INTEGRATION_WORKTREE（默认 <主检出>/../liroam.worktrees/integration）
import fs from 'node:fs';
import path from 'node:path';
import { spawnSync } from 'node:child_process';

function git(cwd, ...args) {
  return spawnSync('git', ['-C', cwd, ...args], { encoding: 'utf8' });
}

function fail(code, text) {
  console.error(`[integrate] ${text}`);
  process.exit(code);
}

const branch = process.argv[2];
if (!branch) fail(2, '用法：node scripts/integrate.mjs <本流分支>');
if (branch === 'integration') fail(2, '不能把 integration 合进自己');

const commonDir = git(process.cwd(), 'rev-parse', '--path-format=absolute', '--git-common-dir').stdout.trim();
if (!commonDir) fail(2, `${process.cwd()} 不在 git 仓库里`);
const wt = process.env.LIROAM_INTEGRATION_WORKTREE || path.join(path.dirname(path.dirname(commonDir)), 'liroam.worktrees', 'integration');
if (!fs.existsSync(wt)) fail(2, `找不到 integration worktree：${wt}`);

const tip = git(wt, 'rev-parse', '--verify', `${branch}^{commit}`);
if (tip.status !== 0) fail(2, `找不到分支 ${branch}`);
const commit = tip.stdout.trim();

const current = git(wt, 'symbolic-ref', '--short', '-q', 'HEAD').stdout.trim();
if (current !== 'integration') fail(1, `${wt} 不在 integration 分支上（当前 ${current || '游离 HEAD'}），请集成负责人先处理`);
if (git(wt, 'status', '--porcelain', '--untracked-files=no').stdout.trim()) fail(1, `${wt} 有未提交的已跟踪改动，请集成负责人先处理`);

const head = git(wt, 'rev-parse', 'HEAD').stdout.trim();
if (git(wt, 'merge-base', '--is-ancestor', commit, head).status === 0) {
  console.log(`[integrate] ${branch}（${commit.slice(0, 9)}）已在 integration 里，无需合入`);
  process.exit(0);
}
if (git(wt, 'merge-base', '--is-ancestor', head, commit).status !== 0) {
  fail(1, `${branch} 没有基于 integration 当前头（${head.slice(0, 9)}）：integration 又前进了。请在本流 worktree 执行 git rebase integration、重跑受影响测试，再运行本命令。`);
}

const merged = git(wt, 'merge', '--ff-only', commit);
if (merged.status !== 0) fail(1, `快进合并失败：${merged.stderr.trim()}`);
console.log(`[integrate] integration ${head.slice(0, 9)} → ${commit.slice(0, 9)}（${branch}）`);
