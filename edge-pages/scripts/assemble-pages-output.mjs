import { cpSync, existsSync, mkdirSync } from "node:fs";
import { resolve } from "node:path";

const [adminDistArg, publicArg, outputArg] = process.argv.slice(2);
if (!adminDistArg || !publicArg || !outputArg) {
  throw new Error("Usage: node assemble-pages-output.mjs <admin-dist> <public-dir> <output-dir>");
}

const adminDist = resolve(adminDistArg);
const publicDir = resolve(publicArg);
const outputDir = resolve(outputArg);
if (!existsSync(resolve(adminDist, "admin.html"))) throw new Error("Koi UI build is missing admin.html");
if (!existsSync(resolve(adminDist, "admin-assets"))) throw new Error("Koi UI build is missing admin-assets");
if (!existsSync(resolve(publicDir, "_headers")) || !existsSync(resolve(publicDir, "_redirects"))) {
  throw new Error("Pages public directory is missing _headers or _redirects");
}

if (existsSync(outputDir)) throw new Error("Pages output must be a fresh directory to avoid stale admin assets");
mkdirSync(outputDir, { recursive: true });
const staleAdminAssets = resolve(publicDir, "admin-assets");
const upstreamDemoIcon = resolve(publicDir, "vite.png");
cpSync(publicDir, outputDir, {
  recursive: true,
  force: true,
  filter: (source) => resolve(source) !== staleAdminAssets && resolve(source) !== upstreamDemoIcon
});
cpSync(adminDist, outputDir, { recursive: true, force: true });

for (const name of ["index.html", "admin.html", "_headers", "_redirects"]) {
  if (!existsSync(resolve(outputDir, name))) throw new Error(`Assembled Pages output is missing ${name}`);
}
