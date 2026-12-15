// 一次性检查：Pages Functions 里每个相对 import 都要能解析到真实文件。
// 之所以值得单独跑：Pages 按文件名挂路径，一个写错的 `../` 部署时不会报错，
// 而是运行时 500 / 404 —— 「函数没打进 bundle」上次就是这么来的。
import { existsSync, readdirSync, readFileSync, statSync } from "node:fs";
import { dirname, join, resolve } from "node:path";

function walk(dir) {
  return readdirSync(dir).flatMap((name) => {
    const full = join(dir, name);
    return statSync(full).isDirectory() ? walk(full) : [full];
  });
}

let checked = 0;
let missing = 0;
for (const file of walk("edge-pages/functions").filter((f) => f.endsWith(".js"))) {
  const source = readFileSync(file, "utf8");
  for (const match of source.matchAll(/from\s+"([^"]+)"/g)) {
    const spec = match[1];
    if (!spec.startsWith(".")) continue;
    checked += 1;
    if (!existsSync(resolve(dirname(file), spec))) {
      missing += 1;
      console.log(`MISSING ${file} -> ${spec}`);
    }
  }
}
console.log(`imports checked: ${checked}, missing: ${missing}`);
process.exitCode = missing === 0 ? 0 : 1;
