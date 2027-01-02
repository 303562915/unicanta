// 线上路由清点：把 `edge-pages/functions/**` 下每个函数都打一遍，确认**部署产物里真的有它**。
//
// 为什么值得单独跑：Pages 是按文件名挂路径的，一个文件写错目录/漏打进 bundle，部署时不会报错，
// 而是运行时 404。之前就踩过（函数没进 bundle）。这个脚本不验业务，只验「这条路存在且按预期守门」。
//
// 判据不是「200」，而是「**不是 404**」：没带凭据的写口应当是 401、纯读口可能是 200/503（额度），
// 405 也算通（方法不对但路由在）。404 才是真的没挂上。
import { readdirSync, statSync } from "node:fs";
import { join } from "node:path";

const BASE = (process.argv[2] ?? "https://unicanta-edge.pages.dev").replace(/\/+$/, "");

function walk(dir) {
  return readdirSync(dir).flatMap((name) => {
    const full = join(dir, name);
    return statSync(full).isDirectory() ? walk(full) : [full];
  });
}

function routeOf(file) {
  // functions/api/v1/comments/like.js -> /api/v1/comments/like
  const relative = file.replace(/\\/g, "/").split("functions/")[1];
  // 动态段（如 admin/[action].js）要填一个真实存在的动作名再探测；直接打字面量 [action]
  // 会被 admin-console 判为未知动作返回 404，误报成「路由没挂上」。
  return "/" + relative.replace(/\.js$/, "").replace(/\/index$/, "").replace(/\[action\]/g, "check");
}

const files = walk("edge-pages/functions").filter((file) => file.endsWith(".js"));
const routes = files.map(routeOf).sort();

let missing = 0;
const rows = [];
for (const route of routes) {
  let status = 0;
  try {
    const response = await fetch(`${BASE}${route}`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: "{}",
    });
    status = response.status;
  } catch (error) {
    status = -1;
  }
  const ok = status !== 404 && status !== -1;
  if (!ok) missing += 1;
  rows.push({ route, status, ok });
  console.log(`${ok ? "OK  " : "MISS"} ${String(status).padStart(4)} ${route}`);
}

console.log(`\n# ${rows.length} 条路由，${rows.length - missing} 条挂上了，${missing} 条 404/连不上`);
process.exitCode = missing === 0 ? 0 : 1;
