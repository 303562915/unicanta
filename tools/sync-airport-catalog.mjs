/**
 * 机场目录同步：每天从公开的机场导航站抓「每家机场的套餐 + 当前活动」，写成
 * `site/airports/catalog.json`，客户端再从我们自己的 Pages 上读（与 `site/db/plans.json` 同一套路）。
 *
 * ── 为什么走 r.jina.ai，而不是直连 / 无头浏览器 ─────────────────────────────
 * 目标站挂了 Cloudflare 托管挑战，实测：
 *   - curl / Invoke-WebRequest 直连（带浏览器 UA 也一样）→ 403 + 挑战页
 *   - Playwright（headless 与 xvfb 有头、stealth 插件都试过）→ 挑战页 90 秒都过不去
 *   - `https://r.jina.ai/<目标 URL>` → 200，返回干净的 markdown（它自己的出口不受限）
 * 所以抓取这一步交给 jina reader，GA 只发一个 HTTP 请求，不需要浏览器。
 *
 * ── 抓得全吗 ───────────────────────────────────────────────────────────────
 * 列表页是前端渲染 + 前端分页（`?page=` / `?p=` / `?offset=` 都返回同一屏），任何通道
 * 都只能拿到首屏那几十家。所以这里以「已有的 slug 名单」为准逐个抓：
 *   - 名单来自 `site/airports/catalog.json` 上一次的结果；
 *   - 每次再抓一次列表页，把新冒出来的 slug 追加进去（会慢慢变全）。
 * 想一次拿到 398 家需要一个不带 CF 的索引源，那不在本脚本范围内。
 *
 * ── 存什么 ─────────────────────────────────────────────────────────────────
 * 名字、slug、套餐（名字/流量/速度/设备/价格/周期）、活动（几折 / 截止日 / 一句摘要）。
 * **不落第三方优惠码、不落任何第三方网址**：这些不该出现在我们的 App 里。
 * 运营方自己的注册入口（`signupUrl`）不来自抓取：从随包目录带过来，并在每次写回时保留。
 *
 * 用法：
 *   node tools/sync-airport-catalog.mjs              # 全量
 *   node tools/sync-airport-catalog.mjs --limit 8    # 只抓前 8 家（调试解析）
 *   DEBUG=1 node tools/sync-airport-catalog.mjs      # 打印解析不出套餐的原文
 */

import { mkdir, readFile, writeFile } from 'node:fs/promises'
import { dirname } from 'node:path'

const BASE = 'https://huarun.win'
const READER = 'https://r.jina.ai/'
const OUT = 'site/airports/catalog.json'
const LIMIT = (() => {
  const i = process.argv.indexOf('--limit')
  return i >= 0 ? Number(process.argv[i + 1]) || 0 : 0
})()
const DEBUG = process.env.DEBUG === '1'
const CONCURRENCY = 1
const REQ_TIMEOUT = 45000
const RETRIES = 2

const sleep = (ms) => new Promise((r) => setTimeout(r, ms))

/** 列表页里混进来的非机场链接。 */
const NON_AIRPORT_SLUGS = new Set(['page', 'tag', 'buy', 'jichang'])

async function readViaReader(path) {
  const url = READER + BASE + path
  for (let attempt = 0; attempt <= RETRIES; attempt++) {
    const ac = new AbortController()
    const timer = setTimeout(() => ac.abort(), REQ_TIMEOUT)
    try {
      const headers = { 'X-Return-Format': 'markdown', 'X-Timeout': '30' }
      // 匿名层额度很紧（跑两轮就 429/401）：仓库里配了 JINA_API_KEY 就带上，没配也能跑。
      if (process.env.JINA_API_KEY) headers.Authorization = `Bearer ${process.env.JINA_API_KEY}`
      const res = await fetch(url, { signal: ac.signal, headers })
      if (!res.ok) throw new Error(`HTTP ${res.status}`)
      const text = await res.text()
      if (!text || text.length < 200) throw new Error(`short body (${text.length})`)
      return text
    } catch (e) {
      if (attempt === RETRIES) throw e
      await sleep(1500 * (attempt + 1))
    } finally {
      clearTimeout(timer)
    }
  }
  return ''
}

/** markdown 里的 `**100**GB / 月` → `100GB / 月`。 */
const stripMarks = (s) => s.replace(/\*\*/g, '').replace(/\*/g, '').trim()

function parsePrice(line) {
  const amount = /¥\s*([\d.]+)/.exec(stripMarks(line))
  if (!amount) return null
  const price = Number(amount[1])
  if (!Number.isFinite(price)) return null
  const rest = stripMarks(line).slice(amount.index + amount[0].length)
  let period = 'unknown'
  if (/按量|一次性|流量包/.test(rest)) period = 'once'
  else if (/daily|日付/.test(rest)) period = 'day'
  else if (/周/.test(rest)) period = 'week'
  else if (/季/.test(rest)) period = 'quarter'
  else if (/半年|semiannual/.test(rest)) period = 'half'
  else if (/两年|三年|年/.test(rest)) period = 'year'
  else if (/月/.test(rest)) period = 'month'
  return { price, period }
}

function parseSpeedDevices(line) {
  if (!line) return { speed: '', devices: '' }
  const body = stripMarks(line).replace(/^速度[:：]\s*/, '')
  const cut = body.indexOf('设备数')
  const speed = (cut >= 0 ? body.slice(0, cut) : body)
    .replace(/最高|（官网标称）|\(官网标称\)/g, '')
    .trim()
  const devices = cut >= 0 ? body.slice(cut).replace(/^设备数[:：]\s*/, '').trim() : ''
  return { speed, devices }
}

/** 一份详情页 markdown → 套餐数组。 */
export function parsePlans(text) {
  const plans = []
  const re = /### ([^\n]+)\n+流量\n+([^\n]+)\n+(?:速度[:：]([^\n]+)\n+)?价格\n+([^\n]+)/g
  let m
  while ((m = re.exec(text)) !== null) {
    const name = stripMarks(m[1])
    if (!name || /^套餐/.test(name) || /个套餐$/.test(name)) continue
    const gb = /([\d.]+)\s*GB/i.exec(stripMarks(m[2]))
    const trafficGb = gb ? Math.round(Number(gb[1])) : 0
    const { speed, devices } = parseSpeedDevices(m[3])
    const pr = parsePrice(m[4])
    if (!pr) continue
    plans.push({ name, trafficGb, speed, devices, price: pr.price, period: pr.period })
  }
  return plans
}

function monthlyPriceOf(plan) {
  const price = Number(plan?.price) || 0
  switch (plan?.period) {
    case 'month': return price
    case 'quarter': return price / 3
    case 'half': return price / 6
    case 'year': return price / 12
    case 'week': return price * 52 / 12
    default: return Infinity
  }
}

/** 顶层摘要格（客户端列表/详情读 price / period / trafficGb / speed / devices，不读 plans）。 */
function summarizePlans(plans) {
  if (!Array.isArray(plans) || plans.length === 0) return null
  const cheapest = [...plans].sort((a, b) =>
    monthlyPriceOf(a) - monthlyPriceOf(b) || (Number(a.price) || 0) - (Number(b.price) || 0)
  )[0]
  if (!cheapest || !(Number(cheapest.price) > 0)) return null
  return {
    trafficGb: Number(cheapest.trafficGb) || 0,
    speed: cheapest.speed || '',
    devices: cheapest.devices || '',
    price: Number(cheapest.price) || 0,
    period: cheapest.period || 'unknown',
  }
}

/** 沿用上一份里的摘要格（这一轮抓不到套餐时，别把已经补上的价格/周期抹掉）。 */
function summaryOf(entry) {
  if (!entry) return null
  if (Number(entry.price) > 0) {
    return {
      trafficGb: Number(entry.trafficGb) || 0,
      speed: entry.speed || '',
      devices: entry.devices || '',
      price: Number(entry.price),
      period: entry.period || 'unknown',
    }
  }
  return summarizePlans(entry.plans) || null
}

/** 活动：只从「套餐」之前的公告里取折扣与截止日，摘要里砍掉链接与优惠码。 */
export function parsePromo(text) {
  const head = text.split('\n## 套餐')[0] || ''
  if (!head) return null
  const tail = head.slice(-2000)
  const discount = /([0-9](?:\.[0-9])?)\s*折/.exec(tail)
  const until =
    /(?:截止|活动时间|有效期)[^\n]{0,14}?([0-9]{4}\s*[年./-]\s*[0-9]{1,2}\s*[月./-]\s*[0-9]{1,2}\s*日?)/.exec(tail) ||
    /([0-9]{4}\s*[年./-]\s*[0-9]{1,2}\s*[月./-]\s*[0-9]{1,2}\s*日?)[^\n]{0,10}(?:23[:：]59|截止)/.exec(tail)
  if (!discount && !until) return null
  const note = tail
    .split('\n')
    .map((s) => stripMarks(s).trim())
    .filter((s) => s.length > 8 && /活动|优惠|折扣|周年|双十一|双 11|限时|特惠|促销/.test(s))
    .join(' ')
    .replace(/https?:\/\/\S+/g, '')
    .replace(/优惠码[:：]?\s*\S+/g, '')
    .replace(/@\S+/g, '')
    .replace(/\s+/g, ' ')
    .trim()
    .slice(0, 120)
  return {
    discount: discount ? Number(discount[1]) : null,
    until: until ? until[1].replace(/\s+/g, '') : null,
    note,
  }
}

/** 详情页第一个 `## 标题` 就是机场名；「社区 / 套餐 / 关于这份目录」是页内小节，跳过。 */
const SECTION_TITLES = /^(社区|套餐|关于这份目录|官网当前套餐|纠错|手机查看)/

function parseName(text, slug) {
  for (const m of text.matchAll(/^## ([^\n]+)$/gm)) {
    const name = stripMarks(m[1]).trim()
    if (name && !SECTION_TITLES.test(name)) return name
  }
  return slug
}

async function main() {
  // 1) 上一次的 slug 名单（顺带当解析失败时的兜底数据）。
  let previous = { entries: [] }
  try {
    previous = JSON.parse(await readFile(OUT, 'utf8'))
  } catch {
    console.log('[seed] no previous catalog, starting from the list page only')
  }
  const known = new Map((previous.entries || []).map((e) => [e.slug, e]))

  // 1.5) 随包那份目录：没有上一份时当 slug 种子；同时它也是**运营方注册入口**（signupUrl）
  //      的唯一来源——抓取只认识"名字 / 套餐 / 活动"，这一格不在源站，必须从这里带下来，
  //      否则每天同步会把这一格刷掉。
  let bundled = { entries: [] }
  try {
    bundled = JSON.parse(
      await readFile('composeApp/src/commonMain/composeResources/files/airports_catalog.json', 'utf8'),
    )
  } catch (e) {
    console.log('[seed] bundled catalog unavailable:', e.message)
  }
  const bundledSignup = new Map(
    (bundled.entries || [])
      .filter((e) => e.slug && e.signupUrl)
      .map((e) => [e.slug, e.signupUrl]),
  )
  // 名字同理：parseName 抓不到 `## 标题` 时会退回 slug，整份目录就会变成一排拼音
  // （`liangxinyun` / `dingjijichang`）。随包那份是人工维护的中文名，优先用它。
  const bundledNames = new Map(
    (bundled.entries || [])
      .filter((e) => e.slug && e.name && e.name !== e.slug)
      .map((e) => [e.slug, e.name]),
  )
  const bundledIcons = new Map(
    (bundled.entries || [])
      .filter((e) => e.slug && e.icon)
      .map((e) => [e.slug, e.icon]),
  )
  if (known.size === 0) {
    for (const e of bundled.entries || []) {
      if (e.slug) known.set(e.slug, { name: e.name, slug: e.slug, plans: [], promo: null })
    }
    console.log(`[seed] ${known.size} slugs from the bundled catalog`)
  }

  // 2) 列表页：首屏那几十家 + 名单里新冒出来的。
  console.log('[list] reading', BASE + '/jichang')
  let list = ''
  try {
    list = await readViaReader('/jichang')
  } catch (e) {
    console.log('[list] failed:', e.message, '— falling back to the previous slugs')
  }
  const listed = new Map()
  for (const m of list.matchAll(/## \[([^\]]+)\]\((https?:\/\/[^)]+\/jichang\/([\w.-]+))\)/g)) {
    listed.set(m[3], stripMarks(m[1]))
  }
  for (const m of list.matchAll(/https?:\/\/huarun\.win\/jichang\/([\w.-]+)/g)) {
    if (!listed.has(m[1])) listed.set(m[1], '')
  }
  console.log(`[list] ${listed.size} slugs on the first screen, ${known.size} known from last run`)

  const slugs = [...new Set([...listed.keys(), ...known.keys()])]
    .filter((s) => !NON_AIRPORT_SLUGS.has(s))
    .sort()
  const targets = LIMIT > 0 ? slugs.slice(0, LIMIT) : slugs
  console.log(`[plan] fetching ${targets.length} detail pages`)

  const entries = []
  const failed = []
  let cursor = 0
  let debugLeft = DEBUG ? 6 : 0

  async function worker() {
    while (cursor < targets.length) {
      const slug = targets[cursor++]
      try {
        const text = await readViaReader(`/jichang/${slug}`)
        const plans = parsePlans(text)
        const promo = parsePromo(text)
        const prev = known.get(slug)
        // 抓到的名字等于 slug = 标题那一步没解析出来，别拿拼音覆盖中文名。
        const parsed = parseName(text, slug)
        const name =
          (parsed && parsed !== slug ? parsed : '') ||
          (prev?.name && prev.name !== slug ? prev.name : '') ||
          bundledNames.get(slug) ||
          listed.get(slug) ||
          slug
        if (plans.length === 0 && debugLeft > 0) {
          debugLeft--
          console.log(`[debug] ${slug}: 0 plans, head:\n${text.slice(0, 900)}\n---`)
        }
        // 抓不到套餐就沿用上一次的数据，别把好数据刷成空。
        const effectivePlans = plans.length > 0 ? plans : prev?.plans || []
        const summary = summarizePlans(effectivePlans) || summaryOf(prev) || {}
        entries.push({
          name,
          slug,
          ...summary,
          icon: prev?.icon || bundledIcons.get(slug) || '',
          plans: effectivePlans,
          promo: promo || prev?.promo || null,
          signupUrl: prev?.signupUrl || bundledSignup.get(slug) || '',
        })
      } catch (e) {
        const prev = known.get(slug)
        if (prev) entries.push({ ...prev, signupUrl: prev.signupUrl || bundledSignup.get(slug) || '' })
        failed.push({ slug, error: String(e && e.message ? e.message : e) })
      }
      if (entries.length % 10 === 0) console.log(`[page] ${entries.length}/${targets.length}`)
      await sleep(900 + Math.floor(Math.random() * 600))
    }
  }
  await Promise.all(Array.from({ length: CONCURRENCY }, worker))

  entries.sort((a, b) => a.slug.localeCompare(b.slug))
  const withPlans = entries.filter((e) => e.plans.length > 0).length
  const totalPlans = entries.reduce((n, e) => n + e.plans.length, 0)
  const withPromo = entries.filter((e) => e.promo).length

  const payload = {
    source: 'catalog',
    updatedAt: new Date().toISOString(),
    count: entries.length,
    entries,
  }
  await mkdir(dirname(OUT), { recursive: true })
  await writeFile(OUT, JSON.stringify(payload, null, 1) + '\n', 'utf8')
  console.log(
    `[done] ${entries.length} airports (${withPlans} with plans, ${totalPlans} plans, ${withPromo} promos) → ${OUT}`,
  )
  if (failed.length) console.log('[failed]', JSON.stringify(failed.slice(0, 20)))
  if (entries.length < targets.length * 0.6) {
    throw new Error(`too many failures: ${entries.length}/${targets.length}`)
  }
}

if (process.argv[1] && process.argv[1].endsWith('sync-airport-catalog.mjs')) {
  main().catch((e) => {
    console.error('[fatal]', e)
    process.exit(1)
  })
}
