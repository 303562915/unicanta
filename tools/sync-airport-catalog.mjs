/**
 * 机场目录同步：从公开的机场导航站抓「每家机场的套餐 + 当前活动」，写成
 * `site/airports/catalog.json`，由 `.github/workflows/airport-catalog-sync.yml` 每天跑一次，
 * 客户端再从我们自己的 Pages 上读这份文件（与 `site/db/plans.json` 同一套路）。
 *
 * 为什么要浏览器：那站挡直连（curl / Invoke-WebRequest 只能拿到 Cloudflare 挑战页），
 * 而且列表页的 398 张卡片是前端渲染出来的、纯 HTML 只有前 45 张。Playwright 渲染完能拿到全部。
 *
 * 抓什么：
 *   - 名字、slug
 *   - 套餐：名字、流量(GB)、速度、设备数、价格、周期
 *   - 活动：只有「几折 / 截止到哪天 / 一句摘要」。**不落优惠码、不落任何第三方网址**，
 *     这些既不该出现在我们的 App 里，也不是用户需要记住的东西。
 *
 * 用法：
 *   node tools/sync-airport-catalog.mjs            # 正常跑，写 site/airports/catalog.json
 *   node tools/sync-airport-catalog.mjs --limit 5  # 只抓前 5 家（调试解析用）
 *   DEBUG=1 node tools/sync-airport-catalog.mjs   # 把解析失败的页面正文前 1200 字打到日志
 */

import { chromium } from 'playwright-extra'
import stealth from 'puppeteer-extra-plugin-stealth'
import { mkdir, writeFile } from 'node:fs/promises'
import { dirname } from 'node:path'

// Cloudflare 的托管挑战会点名无头浏览器：stealth 插件把 `navigator.webdriver`、CDP 痕迹、
// 空 plugins、WebGL vendor 这些特征一并抹掉。配合 workflow 里的 xvfb（真正的有头窗口），
// 才和普通浏览器足够像。
chromium.use(stealth())

const BASE = 'https://huarun.win'
const OUT = 'site/airports/catalog.json'
const LIMIT = (() => {
  const i = process.argv.indexOf('--limit')
  return i >= 0 ? Number(process.argv[i + 1]) || 0 : 0
})()
const DEBUG = process.env.DEBUG === '1'
const CONCURRENCY = 3
const NAV_TIMEOUT = 25000
const RETRIES = 2

/** 金额：`¥2/ 月` / `≈ ¥4 月付` / `¥1daily`。 */
function parsePrice(line) {
  const amount = /¥\s*([\d.]+)/.exec(line)
  if (!amount) return null
  const price = Number(amount[1])
  if (!Number.isFinite(price)) return null
  const rest = line.slice(amount.index + amount[0].length)
  let period = 'unknown'
  if (/按量|一次性|流量包/.test(rest)) period = 'once'
  else if (/daily|日/.test(rest)) period = 'day'
  else if (/周/.test(rest)) period = 'week'
  else if (/季/.test(rest)) period = 'quarter'
  else if (/半年|semiannual/.test(rest)) period = 'half'
  else if (/两年|三年|年/.test(rest)) period = 'year'
  else if (/月/.test(rest)) period = 'month'
  return { price, period }
}

/** `速度：最高20000Mbps设备数：10 台` → { speed, devices }。 */
function parseSpeedDevices(line) {
  if (!line) return { speed: '', devices: '' }
  const body = line.replace(/^速度[:：]\s*/, '')
  const cut = body.indexOf('设备数')
  const speed = (cut >= 0 ? body.slice(0, cut) : body)
    .replace(/最高|（官网标称）|\(官网标称\)/g, '')
    .trim()
  const devices = cut >= 0 ? body.slice(cut).replace(/^设备数[:：]\s*/, '').trim() : ''
  return { speed, devices }
}

/** 一段页面正文 → 套餐数组。 */
export function parsePlans(text) {
  const plans = []
  // 「套餐名 / 流量 / (速度…) / 价格 / 金额」四到五行一组；innerText 里就是这个顺序。
  const re = /(?:^|\n)([^\n]{1,60})\n流量\n([^\n]+)\n(?:速度[:：]([^\n]+)\n)?价格\n([^\n]+)/g
  let m
  while ((m = re.exec(text)) !== null) {
    const name = m[1].trim()
    // 「官网当前套餐」那块会把名字再列一遍，跳过明显的非套餐行。
    if (!name || /^套餐/.test(name) || /个套餐$/.test(name)) continue
    const trafficLine = m[2]
    const gb = /([\d.]+)\s*GB/i.exec(trafficLine)
    const trafficGb = gb ? Math.round(Number(gb[1])) : 0
    const { speed, devices } = parseSpeedDevices(m[3])
    const pr = parsePrice(m[4])
    if (!pr) continue
    plans.push({
      name,
      trafficGb,
      speed,
      devices,
      price: pr.price,
      period: pr.period,
    })
  }
  return plans
}

/** 活动：只在「套餐」之前那段公告里找，并且只留折扣 / 截止 / 一句摘要。 */
export function parsePromo(text) {
  const head = text.split('\n套餐\n')[0] || ''
  const tail = head.slice(-1500)
  if (!tail.trim()) return null
  const discount = /([0-9](?:\.[0-9])?)\s*折/.exec(tail)
  const until =
    /(?:截止|活动时间|有效期)[^\n]{0,12}?([0-9]{4}\s*[年./-]\s*[0-9]{1,2}\s*[月./-]\s*[0-9]{1,2}\s*日?)/.exec(tail) ||
    /([0-9]{4}\s*[年./-]\s*[0-9]{1,2}\s*[月./-]\s*[0-9]{1,2}\s*日?)[^\n]{0,8}(?:截止|23[:：]59)/.exec(tail)
  if (!discount && !until) return null
  // 摘要只取第一句像“活动”的话，砍掉链接、优惠码、@ 名。
  const raw = tail
    .split('\n')
    .map((s) => s.trim())
    .filter((s) => s.length > 6 && /活动|优惠|折扣|周年|双十一|双 11|限时|特惠|促销/.test(s))
    .join(' ')
  const note = raw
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

function parseName(text, slug) {
  const line = text.split('\n').map((s) => s.trim()).find((s) => s.length > 0)
  if (!line) return slug
  return line.replace(/\s*[|｜].*$/, '').replace(/^#+\s*/, '').trim() || slug
}

async function main() {
  const browser = await chromium.launch({
    // 有头（在 xvfb 里跑）：headless 指纹是 Cloudflare 第一个看的东西。
    headless: process.env.HEADFUL !== '0',
    args: ['--no-sandbox', '--disable-blink-features=AutomationControlled'],
  })
  const ctx = await browser.newContext({
    locale: 'zh-CN',
    viewport: { width: 1280, height: 900 },
    userAgent:
      'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36',
    extraHTTPHeaders: { 'Accept-Language': 'zh-CN,zh;q=0.9,en;q=0.8' },
  })
  // 目标站用 Cloudflare 托管挑战。无头浏览器最能被看出来的是 navigator.webdriver 与空 plugins，
  // 这几行把最明显的几个特征抹掉；剩下的靠"多等一会儿"——挑战本身是跑 JS 算出来的，不是验证码。
  await ctx.addInitScript(() => {
    Object.defineProperty(navigator, 'webdriver', { get: () => undefined })
    Object.defineProperty(navigator, 'languages', { get: () => ['zh-CN', 'zh'] })
    Object.defineProperty(navigator, 'plugins', { get: () => [1, 2, 3, 4, 5] })
    Object.defineProperty(navigator, 'hardwareConcurrency', { get: () => 8 })
    // eslint-disable-next-line no-undef
    window.chrome = window.chrome || { runtime: {} }
  })
  const page = await ctx.newPage()

  console.log('[list] opening', BASE + '/jichang')
  await page.goto(BASE + '/jichang', { waitUntil: 'domcontentloaded', timeout: NAV_TIMEOUT })
  // 挑战页标题是「请稍候…」：给它最多 90 秒自己跳过去，别 4 秒就判死。
  const ready = await page
    .waitForFunction(() => document.querySelectorAll('a[href*="/jichang/"]').length >= 10, null, {
      timeout: 90000,
      polling: 1000,
    })
    .then(() => true)
    .catch(() => false)
  const title = await page.title()
  const anchors = await page.$$eval('a', (as) => as.length)
  const sample = await page.$$eval('a[href*="/jichang/"]', (as) =>
    as.map((a) => a.getAttribute('href')).slice(0, 5),
  )
  console.log('[diag] ready =', ready, '| title =', title, '| anchors =', anchors, '| jichang links =', JSON.stringify(sample))
  if (!ready) {
    console.log('[diag] body =', (await page.evaluate(() => document.body.innerText || '')).slice(0, 800))
    throw new Error('blocked by a Cloudflare challenge in the headless browser')
  }
  await page.waitForSelector('a[href*="/jichang/"]', { timeout: NAV_TIMEOUT })
  // 卡片是懒渲染的：滚到底两次，把 398 张都拉出来。
  for (let i = 0; i < 6; i++) {
    await page.evaluate(() => window.scrollTo(0, document.body.scrollHeight))
    await page.waitForTimeout(900)
  }

  const slugs = await page.$$eval('a[href*="/jichang/"]', (as) =>
    as
      .map((a) => a.getAttribute('href') || '')
      .map((h) => h.replace(/^https?:\/\/[^/]+/, '').replace(/^\//, ''))
      .filter((h) => /^jichang\/[\w.-]+$/.test(h))
      .map((h) => h.split('/')[1])
      .filter((s) => s && s !== 'jichang'),
  )
  const unique = [...new Set(slugs)]
  console.log('[list] found', unique.length, 'airports')
  if (unique.length < 100) {
    throw new Error(`only ${unique.length} slugs found — the list page layout probably changed`)
  }

  const targets = LIMIT > 0 ? unique.slice(0, LIMIT) : unique
  const entries = []
  const failed = []
  let debugLeft = DEBUG ? 5 : 0

  async function fetchOne(slug) {
    for (let attempt = 0; attempt <= RETRIES; attempt++) {
      const p = await ctx.newPage()
      try {
        await p.goto(`${BASE}/jichang/${slug}`, { waitUntil: 'domcontentloaded', timeout: NAV_TIMEOUT })
        await p.waitForTimeout(350)
        const text = await p.evaluate(() => document.body.innerText || '')
        const plans = parsePlans(text)
        const promo = parsePromo(text)
        const name = parseName(text, slug)
        if (plans.length === 0 && debugLeft > 0) {
          debugLeft--
          console.log(`[debug] ${slug} parsed 0 plans, body head:\n${text.slice(0, 1200)}\n---`)
        }
        return { name, slug, plans, promo }
      } catch (e) {
        if (attempt === RETRIES) {
          failed.push({ slug, error: String(e && e.message ? e.message : e) })
          return null
        }
        await new Promise((r) => setTimeout(r, 1500 * (attempt + 1)))
      } finally {
        await p.close()
      }
    }
    return null
  }

  let cursor = 0
  async function worker() {
    while (cursor < targets.length) {
      const slug = targets[cursor++]
      const entry = await fetchOne(slug)
      if (entry) entries.push(entry)
      if (entries.length % 25 === 0) console.log(`[page] ${entries.length}/${targets.length}`)
      await new Promise((r) => setTimeout(r, 200 + Math.floor(Math.random() * 250)))
    }
  }
  await Promise.all(Array.from({ length: CONCURRENCY }, worker))
  await browser.close()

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
  if (entries.length < targets.length * 0.8) {
    throw new Error(`too many failures: ${entries.length}/${targets.length}`)
  }
}

if (process.argv[1] && process.argv[1].endsWith('sync-airport-catalog.mjs')) {
  main().catch((e) => {
    console.error('[fatal]', e)
    process.exit(1)
  })
}
