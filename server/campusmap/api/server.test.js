/**
 * 地图补丁服务 server.js 契约自测（Node 直接可跑：`node server/campusmap/api/server.test.js`）。
 * Phase 1 清退契约：公开版**不含任何冷文件用户系统暗链**（无私有 7875 回调、无 /map/api/users 档案代理），
 * 信封在本进程用 RSA 私钥直接解开；管理员档案查询仅存在于私有部署副本。
 */
const assert = require("assert");
const fs = require("fs");

const src = fs.readFileSync(__dirname + "/server.js", "utf8");

// 反向闸门：冷文件暗链绝不能回流进公开源码
assert.ok(!src.includes("pushColdUserEvent"), "公开版禁止残留 pushColdUserEvent 冷文件推送函数");
assert.ok(!src.includes("COLD_USERS_URL"), "公开版禁止残留 COLD_USERS_URL 环境变量依赖");
assert.ok(!src.includes('"/map/api/users"') && !src.includes("'/map/api/users'"), "公开版禁止暴露冷文件用户档案代理路由");
assert.ok(!src.includes("127.0.0.1:7875"), "公开版禁止硬编码 7875 冷文件端口");
assert.ok(!src.includes("/cold/local/"), "公开版禁止调用冷文件 /cold/local/ 内部接口");

// 正向闸门：公开业务契约完整
assert.ok(src.includes("async function openIdentityEnvelope("), "信封必须在本进程直接解密");
assert.ok(src.includes("openIdentityEnvelope(o.env)"), "上传处理必须调用本地解信封函数");
assert.ok(src.includes("req.headers.get(\"x-admin-key\") !== ADMIN_KEY"), "管理接口必须校验 X-Admin-Key");
assert.ok(src.includes("fieldBy"), "共享数据集必须带贡献者代号 fieldBy");
assert.ok(src.includes("if (o.env)"), "上传处理必须支持 env 信封解学号");

console.log("server.js public static contract checks PASS (no cold-users backlink)");
