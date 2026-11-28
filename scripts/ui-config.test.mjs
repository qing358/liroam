import assert from 'node:assert/strict';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import vm from 'node:vm';
import { spawnSync } from 'node:child_process';
import { fileURLToPath } from 'node:url';
import test from 'node:test';

const script = path.join(path.dirname(fileURLToPath(import.meta.url)), 'ui-config.mjs');

const DEPLOY = {
  LIROAM_DEPLOY_BUYER_API_URL: 'https://buyer-api.liroam.example/',
  LIROAM_DEPLOY_MANAGER_API_URL: 'https://admin-api.liroam.example',
  LIROAM_DEPLOY_BUYER_PC_URL: 'https://www.liroam.example',
};

function run(app, env) {
  const out = path.join(fs.mkdtempSync(path.join(os.tmpdir(), 'ui-config-')), 'config.js');
  const clean = Object.fromEntries(Object.entries(process.env).filter(([k]) => !k.startsWith('LIROAM_DEPLOY_')));
  const res = spawnSync(process.execPath, [script, app, out], { env: { ...clean, ...env }, encoding: 'utf8' });
  return { ...res, out };
}

function loadBase(file) {
  const ctx = {};
  vm.runInNewContext(`${fs.readFileSync(file, 'utf8')}\nthis.BASE = BASE;`, ctx);
  return ctx.BASE;
}

test('按部署变量生成生产 config.js：生产 API、买家站地址与端前缀', () => {
  const { status, stderr, out } = run('manager', DEPLOY);
  assert.equal(status, 0, stderr);
  const base = loadBase(out);
  assert.equal(base.API_PROD.manager, 'https://admin-api.liroam.example');
  assert.equal(base.API_PROD.buyer, 'https://buyer-api.liroam.example');
  assert.equal(base.PC_URL, 'https://www.liroam.example');
  assert.equal(base.WAP_URL, '');
  assert.equal(base.PREFIX, '/manager');
});

test('商家端用 /store 前缀；买家端无前缀；H5 地址可选注入', () => {
  const seller = run('seller', DEPLOY);
  assert.equal(seller.status, 0, seller.stderr);
  assert.equal(loadBase(seller.out).PREFIX, '/store');

  const buyer = run('buyer', { ...DEPLOY, LIROAM_DEPLOY_BUYER_H5_URL: 'https://m.liroam.example' });
  assert.equal(buyer.status, 0, buyer.stderr);
  const base = loadBase(buyer.out);
  assert.equal(base.PREFIX, undefined);
  assert.equal(base.WAP_URL, 'https://m.liroam.example');
});

test('缺部署变量时报出变量名并失败，不写出空地址的配置', () => {
  const { status, stderr, out } = run('buyer', { LIROAM_DEPLOY_BUYER_API_URL: DEPLOY.LIROAM_DEPLOY_BUYER_API_URL });
  assert.notEqual(status, 0);
  assert.match(stderr, /LIROAM_DEPLOY_MANAGER_API_URL/);
  assert.match(stderr, /LIROAM_DEPLOY_BUYER_PC_URL/);
  assert.ok(!fs.existsSync(out));
});

test('部署变量不能是本机地址或上游演示站', () => {
  for (const bad of ['http://localhost:39888', 'http://127.0.0.1:8888', 'https://buyer-api.pickmall.cn']) {
    const { status, stderr } = run('buyer', { ...DEPLOY, LIROAM_DEPLOY_BUYER_API_URL: bad });
    assert.notEqual(status, 0, bad);
    assert.match(stderr, /LIROAM_DEPLOY_BUYER_API_URL/);
  }
});

test('未知前端名直接失败', () => {
  const { status, stderr } = run('im', DEPLOY);
  assert.notEqual(status, 0);
  assert.match(stderr, /buyer|seller|manager/);
});

test('新买家站不写 config.js（地址走 nuxt 运行时环境变量），直接失败', () => {
  const { status, stderr } = run('buyer-web', DEPLOY);
  assert.notEqual(status, 0);
  assert.doesNotMatch(stderr, /buyer-web/);
});
