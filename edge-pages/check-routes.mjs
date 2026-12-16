// 守卫：`edge/src` 里出现过的每一条 `/api/v1/...`，线上 Pages 必须有一个同名函数文件。
//
// 为什么需要：Pages 是**文件路由**，`edge/src/index.js` 那张路由表只在 Worker 上生效。
// 线上跑的是 Pages，所以一条新路由只在 index.js / 某个 *-write.js 里加路径、不建同名文件，
// 部署会成功、测试会全绿、Worker 域名下也能用，而**线上安静地 404**。
// 2026-12-16 就这么漏了 `/api/v1/point-my-orders` 与 `/api/v1/post-boost-deletes` 两条。
//
// 只做一处例外：以 `/` 结尾或以 `*` 结尾的路径前缀（页面里做 startsWith 分发的）不查。
import { existsSync, readdirSync, readFileSync, statSync } from "node:fs";
import { join } from "node:path";

const FUNCTIONS_DIR = "edge-pages/functions";
const SOURCE_DIRS = ["edge/src"];

function walk(dir) {
  return readdirSync(dir).flatMap((name) => {
    const full = join(dir, name);
    if (statSync(full).isDirectory()) return walk(full);
    return full.endsWith(".js") && !full.endsWith(".test.js") ? [full] : [];
  });
}

/** 源码里出现过的全部 `/api/v1/...` 字面量。 */
const wanted = new Map();
/** `startsWith("/api/v1/airport-")` 这种前缀分发，不是一条精确路径，不查文件。 */
const prefixes = new Set();
for (const file of SOURCE_DIRS.flatMap(walk)) {
  const source = readFileSync(file, "utf8");
  for (const match of source.matchAll(/"(\/api\/v1\/[A-Za-z0-9/_.-]+)"/g)) {
    const path = match[1].replace(/\/+$/, "");
    if (path === "" || path.endsWith("*")) continue;
    if (!wanted.has(path)) wanted.set(path, new Set());
    wanted.get(path).add(file.replace(/\\/g, "/"));
  }
  for (const match of source.matchAll(/startsWith\("(\/api\/v1\/[^"]*)"\)/g)) prefixes.add(match[1]);
}

let missing = 0;
for (const [path, sources] of [...wanted].sort()) {
  const target = join(FUNCTIONS_DIR, `${path}.js`);
  if (existsSync(target)) continue;
  // 有文件就不报；没有文件时，只有当它确实是一条前缀（被 startsWith 覆盖）才放过。
  if ([...prefixes].some((prefix) => path.startsWith(prefix))) continue;
  missing += 1;
  console.log(`MISSING ${path}`);
  for (const source of sources) console.log(`        ← ${source}`);
}

console.log(`routes checked: ${wanted.size}, missing Pages function files: ${missing}`);
if (missing > 0) {
  console.log(
    "\nPages 按文件名挂路径：上面每一条都要在 edge-pages/functions 下建同名文件，否则线上 404。",
  );
}
process.exitCode = missing === 0 ? 0 : 1;
