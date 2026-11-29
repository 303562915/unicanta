# 抓 https://huarun.win/jichang 的机场价目，生成
# composeApp/src/commonMain/composeResources/files/airports_catalog.json
#
# 为什么不能直接 curl：站点在 Cloudflare 的 managed challenge 后面，无浏览器的请求只会拿到
# 「Just a moment...」那一页（实测 curl / Invoke-WebRequest 都是 5560 字节的挑战页）。
# 所以有两条路：
#
#   1) 浏览器里打开 https://huarun.win/jichang ，Ctrl+S 存成「网页，仅 HTML」，
#      再：  pwsh tools/scrape-huarun-jichang.ps1 -HtmlPath .\jichang.html
#   2) 从浏览器开发者工具里复制 Cookie（至少要有 cf_clearance），再：
#      pwsh tools/scrape-huarun-jichang.ps1 -Cookie 'cf_clearance=...; ...'
#
# 站点首页 SSR 只吐前 45 条左右；要 395 条全量得在浏览器里逐档筛选后各存一份，把
# -HtmlPath 传多次（脚本会合并去重）。
#
# 输出字段与 data/recommend/AirportCatalog.kt 的 CatalogAirport 一一对应。

[CmdletBinding()]
param(
    [string[]] $HtmlPath = @(),
    [string] $Cookie = '',
    [string] $OutPath = 'composeApp/src/commonMain/composeResources/files/airports_catalog.json',
    [string] $Proxy = $env:HTTPS_PROXY
)

$ErrorActionPreference = 'Stop'

$script:Texts = @()

function Get-HtmlViaCookie {
    param([string] $Url, [string] $CookieValue)
    $ua = 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36'
    $tmp = Join-Path $env:TEMP ("huarun_" + [guid]::NewGuid().ToString('N') + '.html')
    $args = @('-sS', '--max-time', '90', '-A', $ua,
        '-H', "cookie: $CookieValue",
        '-H', 'accept: text/html,application/xhtml+xml',
        '-H', 'accept-language: zh-CN,zh;q=0.9',
        '-o', $tmp, $Url)
    if ($Proxy) { $args = @('-x', $Proxy) + $args }
    & curl.exe @args | Out-Null
    if (-not (Test-Path $tmp)) { throw "curl 没写出文件：$Url" }
    return $tmp
}

# 把 HTML 里的卡片链接改写成 markdown 形式：[名字](/jichang/slug)。
# 这样「浏览器存的 HTML」与「web_fetch 出来的 markdown 文本」两种输入能用同一套解析。
# 放在去标签之前：一旦 flatten，slug 就跟着 <a href> 一起没了。
function ConvertTo-MarkdownAnchors {
    param([string] $Html)
    $re = [regex]'(?s)<a\b[^>]*?href="(?:https?://huarun\.win)?/jichang/(?<slug>[a-z0-9\-]+)"[^>]*>(?<inner>.*?)</a>'
    $evaluator = [System.Text.RegularExpressions.MatchEvaluator] {
        param($m)
        $slug = $m.Groups['slug'].Value
        $inner = ($m.Groups['inner'].Value -replace '<[^>]+>', ' ' -replace '\s+', ' ').Trim()
        if (-not $inner) { $inner = $slug }
        "`n## [$inner](/jichang/$slug)`n"
    }
    return $re.Replace($Html, $evaluator)
}

# 把 HTML 摊成文本：卡片之间的换行留住，标签去掉。纯文本保存的页面走这条路也无害。
function ConvertTo-FlatText {
    param([string] $Html)
    $t = $Html -replace '(?s)<script.*?</script>', ' '
    $t = $t -replace '(?s)<style.*?</style>', ' '
    $t = $t -replace '<br\s*/?>', "`n"
    $t = $t -replace '</(h1|h2|h3|h4|p|div|li|a|span|tr|td)', "`n"
    $t = $t -replace '<[^>]+>', ' '
    $t = [System.Net.WebUtility]::HtmlDecode($t)
    return $t
}

$sources = @()
foreach ($p in $HtmlPath) {
    if (-not (Test-Path $p)) { throw "找不到文件：$p" }
    $sources += @{ Name = $p; Html = (Get-Content $p -Raw) }
}
if ($Cookie) {
    $tmp = Get-HtmlViaCookie -Url 'https://huarun.win/jichang' -CookieValue $Cookie
    $sources += @{ Name = $tmp; Html = (Get-Content $tmp -Raw) }
}
if ($sources.Count -eq 0) {
    throw '没有输入：传 -HtmlPath（浏览器另存的页面）或 -Cookie（带 cf_clearance 的 Cookie）。'
}

# 卡片在文本里的形状：
#   ## [名字](/jichang/slug)
#   对应月流量 / 套餐流量
#   500GB
#   速度
#   2000Mbps
#   设备数
#   2 台
#   参考付款金额：¥**123.33**月付
$pattern = '(?ms)^#{1,6}\s*\[(?<name>[^\]]+)\]\(/jichang/(?<slug>[a-z0-9\-]+)\)\s*$'
$entries = [ordered]@{}

# 卡片里那一格可能是 markdown 的「> 引用」「**加粗**」，也可能带着列表符号；取值时统一去掉。
function Get-CellText {
    param([string] $Value)
    $v = $Value -replace '^\s*[>\-\*\|]+\s*', ''
    $v = $v -replace '\*\*', ''
    return $v.Trim()
}

foreach ($src in $sources) {
    $text = ConvertTo-FlatText -Html (ConvertTo-MarkdownAnchors -Html $src.Html)
    $matches = [regex]::Matches($text, $pattern)
    for ($i = 0; $i -lt $matches.Count; $i++) {
        $m = $matches[$i]
        $start = $m.Index + $m.Length
        $end = if ($i + 1 -lt $matches.Count) { $matches[$i + 1].Index } else { $text.Length }
        $block = $text.Substring($start, [Math]::Max(0, $end - $start))

        $name = $m.Groups['name'].Value.Trim()
        $slug = $m.Groups['slug'].Value.Trim()

        $traffic = 0
        $tm = [regex]::Match($block, '(?<!\d)(\d{1,5})\s*GB')
        if ($tm.Success) { $traffic = [int]$tm.Groups[1].Value }

        $speed = ''
        $sm = [regex]::Match($block, '速度\s*(?:\r?\n)+\s*([^\r\n]+)')
        if ($sm.Success) {
            $candidate = Get-CellText $sm.Groups[1].Value
            if ($candidate -notmatch '^设备数$') { $speed = $candidate }
        }

        $devices = ''
        $dm = [regex]::Match($block, '设备数\s*(?:\r?\n)+\s*([^\r\n]+)')
        if ($dm.Success) { $devices = Get-CellText $dm.Groups[1].Value }

        $price = 0.0
        $period = 'unknown'
        $pm = [regex]::Match($block, '¥\s*\**\s*([\d.]+)\s*\**\s*(月付|季付|半年付|年付|周付|daily|按量)?')
        if ($pm.Success) {
            $price = [double]::Parse($pm.Groups[1].Value, [Globalization.CultureInfo]::InvariantCulture)
            $period = switch ($pm.Groups[2].Value) {
                '月付' { 'month' }
                '季付' { 'quarter' }
                '半年付' { 'half' }
                '年付' { 'year' }
                '周付' { 'week' }
                'daily' { 'day' }
                '按量' { 'once' }
                default { 'unknown' }
            }
        }

        if ($name -and $slug) {
            $entries[$slug] = [ordered]@{
                name      = $name
                slug      = $slug
                trafficGb = $traffic
                speed     = $speed
                devices   = $devices
                price     = $price
                period    = $period
            }
        }
    }
}

if ($entries.Count -eq 0) {
    throw '解析出 0 条：页面结构和脚本里的正则对不上了，先打开抓下来的文件确认卡片形状。'
}

$doc = [ordered]@{
    source    = 'huarun.win'
    fetchedAt = (Get-Date).ToString('yyyy-MM-ddTHH:mm:sszzz')
    note      = '华润赢机场目录（https://huarun.win/jichang）抓取的条目，字段取卡片上的原文。价格是站点标注的参考付款金额，不是本应用售卖的价格。'
    entries   = @($entries.Values)
}

$dir = Split-Path -Parent $OutPath
if ($dir -and -not (Test-Path $dir)) { New-Item -ItemType Directory -Path $dir | Out-Null }
$doc | ConvertTo-Json -Depth 6 | Set-Content -Path $OutPath -Encoding utf8
"写入 $OutPath：$($entries.Count) 条"
