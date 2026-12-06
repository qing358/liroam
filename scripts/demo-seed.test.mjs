// 演示目录商品名 / 订单清洗：拦买家可见的测试词与 eSIM 已发货脏单残留
import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import test from 'node:test';

const repoRoot = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const demoSql = () => fs.readFileSync(path.join(repoRoot, 'deploy/dev-demo.sql'), 'utf8');

/** 从 demo_sku / demo_group_sku 的 VALUES 行抽出 goods_name（第 3 列字符串） */
function demoGoodsNames(sql) {
  const names = [];
  for (const line of sql.split('\n')) {
    const m = line.match(/^\s*\(\s*\d+\s*,\s*\d+\s*,\s*'((?:\\'|[^'])*)'/);
    if (m) names.push(m[1].replace(/\\'/g, "'"));
  }
  return names;
}

test('dev-demo 在售商品标题不含 WS/回归/验收/quantity/「演示 A|B」等测试词', () => {
  const names = demoGoodsNames(demoSql());
  assert.ok(names.length >= 9, `应抽出演示商品名，实际 ${names.length}`);
  const pollution = /WS\d|回归|验收|quantity|演示\s*[AB]/i;
  for (const name of names) {
    assert.doesNotMatch(name, pollution, name);
  }
});

test('dev-demo 商品标题不重复粘贴同一规格（如「7 天 5GB 7 天 5GB」）', () => {
  for (const name of demoGoodsNames(demoSql())) {
    const specs = name.match(/\d+\s*天(?:\s*\d+\s*GB)?/g) || [];
    const seen = new Set();
    for (const s of specs) {
      assert.equal(seen.has(s), false, `${name} 重复规格 ${s}`);
      seen.add(s);
    }
  }
});

test('dev-demo 幂等清洗：下架测试标题商品，并软删对应订单与已发货虚拟脏单', () => {
  const sql = demoSql();
  assert.match(sql, /goods_name REGEXP 'WS\[0-9\]\|回归\|验收\|quantity'/);
  assert.match(sql, /order_status = 'DELIVERED'/);
  assert.match(sql, /g\.goods_type = 'VIRTUAL_GOODS'/);
  assert.match(sql, /UPDATE li_order o\nJOIN li_order_item i ON i\.order_sn = o\.sn\nSET o\.delete_flag = b'1'/);
  assert.match(sql, /UPDATE li_goods\nSET delete_flag = b'1', market_enable = 'DOWN'/);
});

test('dev-demo 与 dev-demo-help 不再含「演示品牌甲/乙」「演示供应商 A/B」占位词，口径对齐正式命名', () => {
  const sql = demoSql();
  const helpSql = fs.readFileSync(path.join(repoRoot, 'deploy/dev-demo-help.sql'), 'utf8');
  assert.doesNotMatch(sql, /演示供应商\s*[AB]|演示品牌[甲乙]/);
  assert.doesNotMatch(helpSql, /演示品牌[甲乙]|演示机型/);
  assert.match(sql, /'SUP_A',\s*'Quadcell（冠思）'/);
  assert.match(sql, /'SUP_B',\s*'美区漫游供应商（待接入）'/);
  assert.match(sql, /'轻游 Liroam'/);
  assert.match(helpSql, /'Apple iPhone'/);
  assert.match(helpSql, /'Samsung Galaxy'/);
});

