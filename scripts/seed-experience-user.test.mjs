import assert from 'node:assert/strict';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import test from 'node:test';

import {
  evaluateExperienceCompletion,
  parseExperienceArgs,
  persistLocalExperienceEnv,
  verifyCommissionTriadAlignment,
  withTempMockUnionpayRoute,
} from './seed-experience-user.mjs';

test('parseExperienceArgs 解析默认固定测试账号参数并支持自定义覆盖', () => {
  const def = parseExperienceArgs([], null);
  assert.equal(def.username, 'liroam_demo');
  assert.equal(def.mobile, '13800138800');
  assert.match(def.password, /^Liroam/);

  const custom = parseExperienceArgs(['--username', 'exp_user', '--mobile=13800138899'], null);
  assert.equal(custom.username, 'exp_user');
  assert.equal(custom.mobile, '13800138899');
  assert.throws(() => parseExperienceArgs(['--mobile', '12345']), /11 位/);
});

test('withTempMockUnionpayRoute 在成功与抛错分支下都在 finally 中恢复关闭 PC+UNIONPAY 且不碰微信支付宝', async () => {
  const calls = [];
  const fakeMgr = {
    async get(url) {
      calls.push(['GET', url]);
      if (url === '/manager/liroam/payment-routing/routes') {
        return [
          { terminal: 'PC', paymentMethod: 'WECHAT', channelCode: 'LAKALA', enabled: true, priority: 10 },
          { terminal: 'PC', paymentMethod: 'UNIONPAY', channelCode: 'LAKALA', enabled: false, priority: 30 },
        ];
      }
      return [];
    },
    async put(url, body) {
      calls.push(['PUT', url, body]);
      return body;
    },
  };

  const okRes = await withTempMockUnionpayRoute(fakeMgr, async () => {
    calls.push(['WORK', 'run']);
    return 'done';
  });
  assert.equal(okRes, 'done');

  const routePuts = calls.filter(([m, u]) => m === 'PUT' && u === '/manager/liroam/payment-routing/routes');
  assert.equal(routePuts.length, 2);
  assert.deepEqual(routePuts[0][2].routes, [
    { terminal: 'PC', paymentMethod: 'UNIONPAY', channelCode: 'MOCK', enabled: true, priority: 30 },
  ]);
  assert.deepEqual(routePuts[1][2].routes, [
    { terminal: 'PC', paymentMethod: 'UNIONPAY', channelCode: 'LAKALA', enabled: false, priority: 30 },
  ]);

  // 异常分支同样必须执行恢复关闭
  calls.length = 0;
  await assert.rejects(
    () => withTempMockUnionpayRoute(fakeMgr, async () => {
      throw new Error('模拟中途失败');
    }),
    /模拟中途失败/,
  );
  const failPuts = calls.filter(([m, u]) => m === 'PUT' && u === '/manager/liroam/payment-routing/routes');
  assert.equal(failPuts.length, 2);
  assert.equal(failPuts[1][2].routes[0].enabled, false);
});

test('verifyCommissionTriadAlignment 与 evaluateExperienceCompletion 校验三端佣金恒等式与幂等跳过', () => {
  const summary = {
    agent: true,
    availableFen: 1246,
    settleableFen: 1746,
    inFlightFen: 500,
    pendingFen: 2586,
    withdrawnFen: 1500,
  };
  const managerBalance = {
    pendingFen: 2586,
    settleableFen: 1746,
    withdrawnFen: 1500,
    inFlightFen: 500,
  };
  assert.doesNotThrow(() => verifyCommissionTriadAlignment(summary, { ...summary }, managerBalance));
  assert.throws(
    () => verifyCommissionTriadAlignment(summary, { ...summary, availableFen: 999 }, managerBalance),
    /不一致/,
  );

  assert.equal(evaluateExperienceCompletion({
    cardsCount: 11,
    entriesCount: 6,
    withdrawalsCount: 2,
    summary,
  }), true);
  assert.equal(evaluateExperienceCompletion({
    cardsCount: 3,
    entriesCount: 6,
    withdrawalsCount: 2,
    summary,
  }), false);
});

test('persistLocalExperienceEnv 以 0600 权限写入本地凭证文件且 parseExperienceArgs 可读取回退值', () => {
  const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), 'liroam-exp-env-'));
  const envFile = path.join(tmpDir, '.env.experience.local');
  try {
    persistLocalExperienceEnv(envFile, {
      username: 'liroam_demo',
      mobile: '13800138800',
      password: ['Demo', 'Pass99'].join(''),
    });
    const st = fs.statSync(envFile);
    assert.equal(st.mode & 0o777, 0o600);
    const parsed = parseExperienceArgs([], envFile);
    assert.equal(parsed.username, 'liroam_demo');
    assert.equal(parsed.mobile, '13800138800');
    assert.equal(parsed.password, ['Demo', 'Pass99'].join(''));
  } finally {
    fs.rmSync(tmpDir, { recursive: true, force: true });
  }
});
