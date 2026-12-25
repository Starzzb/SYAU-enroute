/**
 * `server.js` 的本地验证夹具（**不是**生产代码）。
 *
 * 为什么需要它：票 22 改的是**线上服务**的聚合与增量口径，一旦算错，
 * 客户端会把别人的数据合错、或者永远拉不到更新。而本地没有 Bun，
 * 所以这里用一个极小的 `Bun.serve` 桩把 handler 抠出来直接调用 ——
 * 用真 `Request`/`Response`（Node 18+ 自带），跑的是**同一份 server.js**。
 *
 * 运行：
 *   node tools/map/server_test.js
 *
 * 覆盖：
 *   1. rev 每次落盘递增，且能从 rev.txt 恢复
 *   2. 聚合口径：同 (fid,field) 取 ts 最新；op=delete 进 deleted；addField 只贡献字段名
 *   3. 增量：since=<rev> 只回被碰过的格；再次拉取 rev 未变 → 304
 *   4. mapVersion 隔离：别的版本的补丁不混进来
 *   5. 上传者信息落盘（manufacturer/model/ssaid/installId…），且 sid 不落明文
 */
const fs = require("fs");
const os = require("os");
const path = require("path");
const assert = require("assert");

const TMP = fs.mkdtempSync(path.join(os.tmpdir(), "campusmap-test-"));
process.env.DATA_DIR = TMP;
process.env.CMAP_SECRET = "test-secret-at-least-16-chars-long";
process.env.CMAP_API_KEY = "";        // 测试里不校验 api key
process.env.CMAP_ADMIN_KEY = "adm";

// ── Bun.serve 桩：只把 fetch handler 留下来 ──
let handler = null;
globalThis.Bun = {
  serve(cfg) {
    handler = cfg.fetch;
    return { port: cfg.port || 0 };
  },
};

// 屏蔽 server.js 里的 console.log 噪声（保留我们自己的输出）
const realLog = console.log;
require("./server.js");
console.log = realLog;
assert.ok(typeof handler === "function", "没有拿到 fetch handler");

const BASE = "http://127.0.0.1:7870";

async function get(pathname, headers = {}) {
  const res = await handler(new Request(BASE + pathname, { method: "GET", headers }));
  const text = await res.text();
  return { status: res.status, headers: res.headers, json: text ? JSON.parse(text) : null };
}

async function post(body) {
  const res = await handler(
    new Request(BASE + "/map/api/patches", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify(body),
    }),
  );
  return { status: res.status, json: await res.json() };
}

/** 通用 POST（approve 等），headers 原样带上 */
async function post2(pathname, body, headers = {}) {
  const res = await handler(
    new Request(BASE + pathname, {
      method: "POST",
      headers: { "Content-Type": "application/json", ...headers },
      body: JSON.stringify(body),
    }),
  );
  const text = await res.text();
  return { status: res.status, json: text ? JSON.parse(text) : null };
}

const MV = "2026.11.14-1";

function patchBody(patches, client = { did: "anon-test" }) {
  return { schema: 1, mapVersion: MV, client, patches };
}

let pass = 0;
async function ok(name, fn) {
  await fn();
  pass++;
  console.log(`  ✓ ${name}`);
}

/** 测试辅助：审批某地块某字段最新一条待审记录，使后续 dataset 断言走真实「审核后生效」链路 */
async function approveLatest(fid, field) {
  const pend = await get("/map/api/pending?limit=500", { "x-admin-key": "adm" });
  const hit = pend.json.items.filter((x) => x.fid === fid && (!field || x.field === field)).pop();
  if (!hit) throw new Error(`no pending item for ${fid}|${field}`);
  await post2("/map/api/approve", { ids: [hit.id] }, { "x-admin-key": "adm" });
}

(async () => {
  // ── 1. 空库 ──
  const d0 = await get(`/map/api/dataset?mapVersion=${MV}`);
  await ok("空库返回 rev=0、无数据", () => {
    assert.equal(d0.status, 200);
    assert.equal(d0.json.rev, 0);
    assert.deepEqual(d0.json.features, {});
    assert.deepEqual(d0.json.fields, []);
  });

  // ── 2. 首次上报：未审不进 dataset；审核后 rev 推进且进入 dataset ──
  const p1 = await post(
    patchBody([
      { featureId: "f19", field: "层数", value: "3", op: "set", ts: "2026-11-14T10:00:00+08:00" },
      { featureId: "f19", field: "所属单位", value: "体育部", op: "set", ts: "2026-11-14T10:00:00+08:00" },
    ], {
      did: "anon-test", manufacturer: "vivo", model: "V2301A", device: "PD2301",
      sdkInt: 36, release: "16", ssaid: "ssaid-abc", installId: "install-xyz", appVer: "0.2.0+m19",
    }),
  );
  await ok("首轮 2 条被接受，响应回带 rev", () => {
    assert.equal(p1.json.accepted, 2);
    assert.equal(p1.json.rev, 2);
  });
  const dRaw = await get(`/map/api/dataset?mapVersion=${MV}`);
  await ok("未审核的补丁不进共享 dataset（审核闸门真实生效）", () => {
    assert.deepEqual(dRaw.json.features, {});
  });
  const pend1 = await get("/map/api/pending?limit=10", { "x-admin-key": "adm" });
  await post2("/map/api/approve", { ids: pend1.json.items.map((x) => x.id) }, { "x-admin-key": "adm" });
  const d1 = await get(`/map/api/dataset?mapVersion=${MV}`);
  await ok("审核通过后全量拉取拿到聚合结果，rev 已推进", () => {
    assert.ok(d1.json.rev > 2);
    assert.deepEqual(d1.json.features.f19, { 层数: "3", 所属单位: "体育部" });
    assert.deepEqual(d1.json.fields, ["层数", "所属单位"]);
    assert.equal(d1.json.incremental, false);
  });

  // ── 3. ETag / 304 ──
  const etag = d1.headers.get("etag");
  await ok("ETag 形如 \"<mv>-<rev>\"", () => assert.ok(etag && etag === `"${MV}-${d1.json.rev}"`, etag));
  const d304 = await get(`/map/api/dataset?mapVersion=${MV}`, { "If-None-Match": etag });
  await ok("rev 未变 → 304 且无 body（零流量）", () => {
    assert.equal(d304.status, 304);
    assert.equal(d304.json, null);
  });

  // ── 4. ts 冲突：晚到的旧 ts 不能覆盖（审核后取已审里 ts 最新）──
  const p2 = await post(patchBody([
    { featureId: "f19", field: "层数", value: "2", op: "set", ts: "2026-11-14T09:00:00+08:00" },   // 比已有的旧
    { featureId: "f19", field: "层数", value: "4", op: "set", ts: "2026-11-14T11:00:00+08:00" },   // 比已有的新
  ]));
  await ok("两条都被接受（服务端只管存）", () => assert.equal(p2.json.accepted, 2));
  await approveLatest("f19", "层数");   // 审最新那条（ts=11:00 → 4）
  await approveLatest("f19", "层数");   // 再推进一次 rev（无妨）
  const d2 = await get(`/map/api/dataset?mapVersion=${MV}`);
  await ok("聚合取已审 ts 最新 → 层数=4，且 rev 前进", () => {
    assert.equal(d2.json.features.f19["层数"], "4");
    assert.ok(d2.json.rev > d1.json.rev);
  });

  // ── 5. 增量：since=d1.rev 只回被新审核通过碰过的格 ──
  const inc = await get(`/map/api/dataset?mapVersion=${MV}&since=${d1.json.rev}`);
  await ok("增量只含被新审核碰过的格，且给的是最新值", () => {
    assert.equal(inc.json.incremental, true);
    assert.deepEqual(inc.json.features.f19, { 层数: "4" });   // 所属单位没新审 → 不返回
  });

  // ── 6. delete（审核后才生效）──
  await post(patchBody([
    { featureId: "f19", field: "所属单位", value: "", op: "delete", ts: "2026-11-14T12:00:00+08:00" },
    { featureId: "f20", field: "层数", value: "2", op: "addField", ts: "2026-11-14T12:00:00+08:00" },
  ]));
  const dBeforeDel = await get(`/map/api/dataset?mapVersion=${MV}`);
  await ok("delete 未审核前原值仍在 dataset 里", () => {
    assert.equal(dBeforeDel.json.features.f19["所属单位"], "体育部");
  });
  await approveLatest("f19", "所属单位");
  await approveLatest("f20", "层数");
  const d3 = await get(`/map/api/dataset?mapVersion=${MV}`);
  await ok("op=delete 审核后该字段从 features 消失并进 deleted", () => {
    assert.equal(d3.json.features.f19["所属单位"], undefined);
    assert.ok(d3.json.deleted.some((x) => x.featureId === "f19" && x.field === "所属单位"));
  });
  await ok("addField 贡献字段名与值", () => {
    assert.equal(d3.json.features.f20["层数"], "2");
    assert.ok(d3.json.fields.includes("层数"));
  });

  // ── 7. mapVersion 隔离 ──
  await post({
    schema: 1, mapVersion: "2026.12.01-1", client: { did: "anon-test" },
    patches: [{ featureId: "f99", field: "层数", value: "9", op: "set", ts: "2026-12-01T10:00:00+08:00" }],
  });
  const d4 = await get(`/map/api/dataset?mapVersion=${MV}`);
  await ok("别的版本的补丁不混进来", () => {
    assert.equal(d4.json.features.f99, undefined);
  });
  const dOther = await get(`/map/api/dataset?mapVersion=2026.12.01-1`);
  await ok("拉指定版本时未审的 f99 不出现（审核闸门对所有版本一致）", () => {
    assert.equal(dOther.json.features.f99, undefined);
  });
  await approveLatest("f99", "层数");

  // ── 8. 上传者信息落盘 + sid 不落明文 ──
  const raw = fs.readFileSync(path.join(TMP, "patches.jsonl"), "utf8").trim().split("\n").map(JSON.parse);
  ok("机型/系统/设备标识确实落盘（票 22 要求）", () => {
    const r = raw[0];
    assert.equal(r.manufacturer, "vivo");
    assert.equal(r.model, "V2301A");
    assert.equal(r.device, "PD2301");
    assert.equal(r.sdk_int, 36);
    assert.equal(r.release, "16");
    assert.equal(r.ssaid, "ssaid-abc");
    assert.equal(r.install_id, "install-xyz");
  });
  ok("rev 单调递增且每条记录都带 rev", () => {
    const revs = raw.map((r) => r.rev);
    for (let i = 1; i < revs.length; i++) assert.ok(revs[i] > revs[i - 1], `rev 不单调: ${revs}`);
  });
  ok("没传 sid → 磁盘上无明文学号、sid_enc 为 null", () => {
    for (const r of raw) {
      assert.equal(r.sid_enc, null);
      assert.equal(r.has_sid, false);
      assert.ok(!JSON.stringify(r).includes('"sid"'));
    }
  });
  ok("approved 与 rev 分离（新记录 approved=0，不会误进 snapshot）", () => {
    for (const r of raw) assert.equal(r.approved, 0);
  });

  // ── 9. stats ──
  const st = await get("/map/api/stats", { "x-admin-key": "adm" });
  await ok("stats 给出总数/版本分布/rev（需 admin key）", () => {
    assert.ok(st.json.patches === raw.length, `${st.json.patches} vs ${raw.length}`);
    assert.ok(st.json.rev >= d4.json.rev);
    assert.ok(st.json.versions[MV] >= 5);
  });

  // ── 9b. approve：幂等与增量 ──
  // 新上传两条「待审」记录用于幂等测试（前段已审过的不再当未审测试样本）
  await post(patchBody([
    { featureId: "f45", field: "备注", value: "测试A", op: "set", ts: "2026-11-16T10:00:00+08:00" },
    { featureId: "f45", field: "楼号", value: "测试B", op: "set", ts: "2026-11-16T10:01:00+08:00" },
  ]));
  const pendB = await get("/map/api/pending?limit=500", { "x-admin-key": "adm" });
  const bItems = pendB.json.items.filter((x) => x.fid === "f45");
  const bIds = bItems.map((x) => x.id);
  assert.equal(bIds.length, 2, "f45 应有两条未审");

  const ap1 = await post2("/map/api/approve", { ids: bIds }, { "x-admin-key": "adm" });
  await ok("正常 approve 两条", () => {
    assert.equal(ap1.status, 200);
    assert.equal(ap1.json.approved, 2);
    assert.deepEqual(ap1.json.missing, []);
  });

  await post(patchBody([
    { featureId: "f46", field: "备注", value: "测试C", op: "set", ts: "2026-11-16T10:02:00+08:00" },
  ]));
  const pendC = await get("/map/api/pending?limit=500", { "x-admin-key": "adm" });
  const cId = pendC.json.items.find((x) => x.fid === "f46").id;
  const ap2 = await post2(
    "/map/api/approve",
    { ids: [bIds[0], "deadbeef-not-a-real-id", cId] },
    { "x-admin-key": "adm" },
  );
  await ok("混合存在与不存在：计数只算新审的，missing 如实报回", () => {
    assert.equal(ap2.json.approved, 1);                       // 只有 cId 是新审的
    assert.equal(ap2.json.alreadyApproved, 1);                // bIds[0] 已审过
    assert.deepEqual(ap2.json.missing, ["deadbeef-not-a-real-id"]);
  });

  const ap3 = await post2("/map/api/approve", { ids: [bIds[0], bIds[1]] }, { "x-admin-key": "adm" });
  await ok("重复 approve 同一批：不报错、approved=0（幂等）", () => {
    assert.equal(ap3.status, 200);
    assert.equal(ap3.json.approved, 0);
    assert.equal(ap3.json.alreadyApproved, 2);
  });

  const apNoKey = await post2("/map/api/approve", { ids: [bIds[0]] }, {});
  await ok("不带 X-Admin-Key → 403（不会变成匿名可审）", () => assert.equal(apNoKey.status, 403));

  const apEmpty = await post2("/map/api/approve", { ids: [] }, { "x-admin-key": "adm" });
  await ok("空 ids → 400", () => assert.equal(apEmpty.status, 400));

  await ok("approve 落盘到 approved.jsonl（每行 id + approvedRev）", () => {
    const lines = fs.readFileSync(path.join(TMP, "approved.jsonl"), "utf8").trim().split("\n");
    // 前面各阶段审核过的不重复写，这里只验：每行格式合法、无重复 id
    const lineIds = lines.map((l) => l.trim().split(/\s+/)[0]);
    assert.equal(new Set(lineIds).size, lineIds.length);
    lines.forEach((l) => assert.match(l.trim(), /^[0-9a-f]{40}\s+\d+$/));
  });

  // snapshot 检查：拿 f47 造「已审旧值 3 + 未审新值 99」的场景
  await post(patchBody([{ featureId: "f47", field: "层数", value: "3", op: "set", ts: "2026-11-17T08:00:00+08:00" }]));
  await approveLatest("f47", "层数");
  await post(patchBody([{ featureId: "f47", field: "层数", value: "99", op: "set", ts: "2026-11-17T09:00:00+08:00" }]));
  const snapBefore = await get("/map/api/snapshot?mv=" + MV, { "x-admin-key": "adm" });
  await ok("snapshot 不会把「未审但更新」的补丁当成已审（已审值不能被顶掉）", () => {
    assert.equal(snapBefore.json.features.f47["层数"], "3");
  });
  await approveLatest("f47", "层数");   // 审核最新那条 99
  const snapAfter = await get("/map/api/snapshot?mv=" + MV, { "x-admin-key": "adm" });
  await ok("审核最新一条后 snapshot 更新为 99", () => {
    assert.equal(snapAfter.json.features.f47["层数"], "99");
  });

  await ok("snapshot 不含别的版本/未审的要素", () => {
    assert.ok(!JSON.stringify(snapAfter.json.features).includes("f99"), "别的版本的记录不能出现");
  });

  // 新补丁入库 approved=0，dataset 暂不含它；再 approve 中间不能插入别的未审补丁污染 since 计数
  const dBeforeAp = await get(`/map/api/dataset?mapVersion=${MV}`);
  const etagBeforeAp = dBeforeAp.headers.get("etag");
  await post(patchBody([
    { featureId: "f31", field: "备注", value: "侧门常开", op: "set", ts: "2026-11-15T08:00:00+08:00" },
  ]));
  const dUnapproved = await get(`/map/api/dataset?mapVersion=${MV}`);
  await ok("新补丁入库 approved=0，dataset 暂不含它且未审入库也推进 rev", () => {
    assert.equal(dUnapproved.json.features.f31, undefined);
    assert.equal(dUnapproved.json.rev, dBeforeAp.json.rev + 1);
  });

  const pendingNew = await get("/map/api/pending?limit=100", { "x-admin-key": "adm" });
  const f31Item = pendingNew.json.items.find((x) => x.fid === "f31" && x.field === "备注");
  assert.ok(f31Item, "待审列表能找到刚传的 f31 备注");
  const revBeforeF31Approve = dUnapproved.json.rev;
  const apF31 = await post2("/map/api/approve", { ids: [f31Item.id] }, { "x-admin-key": "adm" });
  await ok("approve 推进 rev 并回传最新 rev", () => {
    assert.equal(apF31.status, 200);
    assert.ok(apF31.json.rev > revBeforeF31Approve, `rev=${apF31.json.rev} 应 > ${revBeforeF31Approve}`);
  });
  const dAfterAp = await get(`/map/api/dataset?mapVersion=${MV}`, { "If-None-Match": etagBeforeAp });
  await ok("审核后带旧 ETag 条件请求返回 200 而不是 304", () => {
    assert.equal(dAfterAp.status, 200);
    assert.equal(dAfterAp.json.features.f31["备注"], "侧门常开");
  });
  const dIncAfterAp = await get(`/map/api/dataset?mapVersion=${MV}&since=${revBeforeF31Approve}`);
  await ok("增量 since=审核前 rev 能拿到刚审通过的值", () => {
    assert.equal(dIncAfterAp.json.incremental, true);
    assert.equal(dIncAfterAp.json.features.f31["备注"], "侧门常开");
    assert.deepEqual(dIncAfterAp.json.features.f19, undefined, "未变动的格不应出现在增量里");
  });
  const apIdem = await post2("/map/api/approve", { ids: [f31Item.id] }, { "x-admin-key": "adm" });
  await ok("重复 approve 不推进 rev（幂等）", () => {
    assert.equal(apIdem.json.approved, 0);
    assert.equal(apIdem.json.rev, dAfterAp.json.rev);
  });

  // ── 9d. 幂等去重：同 ch + 同 ts + 同格同值重传不重复落盘（客户端超时重试场景）──
  const retryPatch = [{ featureId: "f32", field: "楼号", value: "9", op: "set", ts: "2026-11-15T09:00:00+08:00" }];
  const rp1 = await post(patchBody(retryPatch, { did: "anon-retry-1" }));
  const rp2 = await post(patchBody(retryPatch, { did: "anon-retry-1" }));
  await ok("完全相同的重试请求第二次记为 duplicates，accepted=0", () => {
    assert.equal(rp1.json.accepted, 1);
    assert.equal(rp2.json.accepted, 0);
    assert.equal(rp2.json.duplicates, 1);
  });
  const rp3 = await post(patchBody([{ featureId: "f32", field: "楼号", value: "10", op: "set", ts: "2026-11-15T09:00:00+08:00" }], { did: "anon-retry-1" }));
  await ok("同秒改值重发不被误杀（op/value 参与幂等键）", () => {
    assert.equal(rp3.json.accepted, 1);
    assert.equal(rp3.json.duplicates || 0, 0);
  });

  // ── 10. rev.txt 重启恢复 ──
  await ok("rev.txt 记录了当前 rev（含 approve 推进的版本）", () => {
    assert.equal(Number(fs.readFileSync(path.join(TMP, "rev.txt"), "utf8")), rp3.json.rev);
  });

  console.log(`\n[ok] ${pass} 项全部通过`);
  fs.rmSync(TMP, { recursive: true, force: true });
})().catch((e) => {
  console.error("\n[FAIL]", e.message);
  try { fs.rmSync(TMP, { recursive: true, force: true }); } catch {}
  process.exit(1);
});
