// 迁移 SQL 的语句切分：按顶层分号切，跳过字符串 / `--` 行注释 / `/* */` 块注释里的分号，
// 并把 `CREATE TRIGGER ... BEGIN ... END;` 当成一条（内部的分号不能切）。
//
// 用途：
//   * `apply-d1-migrations.mjs`：逐条发 D1 的 `/query`（一次只收一条语句）；
//   * `verify-writes-sqlite.mjs` / 本地 SQLite 测试：一次全量套迁移。
// 之前两处都按 `split(";")` 硬切，2026-12-17 的 `0070_legacy_recovery_freeze.sql`（CREATE TRIGGER
// 体内带分号）会让切出来的第一段停在 `BEGIN` 前，报 `incomplete input`，整份迁移打不上去。
export function splitStatements(sql) {
  const statements = [];
  let current = "";
  let quote = null;
  let lineComment = false;
  let blockComment = false;
  let triggerDepth = 0;
  let caseDepth = 0;
  const isWordChar = (ch) => /[A-Za-z0-9_]/.test(ch);
  let i = 0;
  while (i < sql.length) {
    const ch = sql[i];
    const next = sql[i + 1];
    if (lineComment) {
      current += ch;
      if (ch === "\n") lineComment = false;
      i += 1;
      continue;
    }
    if (blockComment) {
      current += ch;
      if (ch === "*" && next === "/") {
        current += next;
        blockComment = false;
        i += 2;
        continue;
      }
      i += 1;
      continue;
    }
    if (quote) {
      current += ch;
      if (ch === quote) {
        if (next === quote) {
          current += next;
          i += 2;
          continue;
        }
        quote = null;
      }
      i += 1;
      continue;
    }
    if (ch === "-" && next === "-") {
      current += ch + next;
      lineComment = true;
      i += 2;
      continue;
    }
    if (ch === "/" && next === "*") {
      current += ch + next;
      blockComment = true;
      i += 2;
      continue;
    }
    if (ch === "'" || ch === '"') {
      quote = ch;
      current += ch;
      i += 1;
      continue;
    }
    if (isWordChar(ch)) {
      let j = i;
      while (j < sql.length && isWordChar(sql[j])) j += 1;
      const word = sql.slice(i, j).toUpperCase();
      if (triggerDepth > 0 && word === "CASE") caseDepth += 1;
      else if (word === "BEGIN") triggerDepth += 1;
      else if (word === "END" && triggerDepth > 0) {
        if (caseDepth > 0) caseDepth -= 1;
        else triggerDepth -= 1;
      }
      current += sql.slice(i, j);
      i = j;
      continue;
    }
    if (ch === ";" && triggerDepth === 0) {
      const statement = current.trim();
      if (statement.length > 0) statements.push(statement);
      current = "";
      i += 1;
      continue;
    }
    current += ch;
    i += 1;
  }
  const tail = current.trim();
  if (tail.length > 0) statements.push(tail);
  return statements;
}
