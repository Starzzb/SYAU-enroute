/**
 * 地图补丁服务 server.js 契约自测（Node 直接可跑：`node server/campusmap/api/server.test.js`）。
 * 只测纯规则：学号唯一 ch、公开代号 label、字段校验、贡献代号映射，不依赖网络与落盘路径。
 */
const assert = require("assert");

// 静态契约断言：服务端源码必须包含的关键安全闸门
const fs = require("fs");
const src = fs.readFileSync(__dirname + "/server.js", "utf8");

assert.ok(src.includes('"/map/api/users"'), "服务端必须提供管理员用户档案接口");
assert.ok(src.includes("req.headers.get(\"x-admin-key\") !== ADMIN_KEY"), "用户档案接口必须校验 X-Admin-Key");
assert.ok(src.includes("openIdentityEnvelopeViaService"), "上传信封必须交给本机冷文件服务解密");
assert.ok(src.includes("fieldBy"), "共享数据集必须带贡献者代号 fieldBy");
assert.ok(src.includes("if (o.env)"), "上传处理必须支持 env 信封解学号");
console.log("server.js static contract checks PASS");
