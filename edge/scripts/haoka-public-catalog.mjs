import { curlWithProxyFallback } from "./haoka-proxy-utils.mjs";

const H5_BASE = "https://h5api.lot-ml.com";
const SHOP_ID = "10eb0e6a17528dd3";
const PAGE_SIZE = 20;
const MAX_PAGES = 40;

function pageUrl(operator, page) {
  const params = new URLSearchParams({
    Id: SHOP_ID,
    title: "",
    Province: "全部",
    City: "全部",
    PriceTime: "优惠时间",
    LiuLiang: "可用流量",
    Tonghua: "通话时长",
    Operator: operator,
    page: String(page),
    limit: String(PAGE_SIZE),
  });
  return `${H5_BASE}/api/ProductEn/Index2?${params}`;
}

function text(value) {
  return String(value ?? "").trim();
}

function list(value) {
  if (Array.isArray(value)) return value.map(text).filter(Boolean);
  return text(value).split(/[,，]/).map((item) => item.trim()).filter(Boolean);
}

async function getPage(operator, page, proxy) {
  const body = await curlWithProxyFallback(proxy, (selected) => [
    "-sS", "--max-time", "30", "--proxy", selected, pageUrl(operator, page),
  ], { maxBuffer: 4 * 1024 * 1024 });
  return JSON.parse(body);
}

function mapProduct(item, category) {
  return {
    id: text(item?.productIDStr || item?.productID),
    name: text(item?.name),
    isp: text(item?.isp),
    image: text(item?.path),
    taocan: text(item?.taocan),
    nowPrice: text(item?.nowPrice),
    oldPrice: text(item?.oldPrice),
    priceUnit: text(item?.priceUnitStr),
    generalData: text(item?.tyLiuliang),
    directData: text(item?.dxLiuliang),
    minutes: text(item?.tonghua),
    age1: Number(item?.age1) || 0,
    age2: Number(item?.age2) || 0,
    keywords: list(item?.keywords),
    sales: Number(item?.sales) || 0,
    shareUrl: text(item?.shareUrl),
    recommended: text(item?.zhutui).toLowerCase() === "true",
    category,
  };
}

/** Fetch the same public store fields the app uses, through the selected domestic proxy. */
export async function fetchHaokaPublicCatalog(proxy) {
  const out = new Map();
  for (const [category, operator] of [["mobile", "精选"], ["broadband", "宽带"]]) {
    let total = 0;
    for (let page = 1; page <= MAX_PAGES; page++) {
      const body = await getPage(operator, page, proxy);
      if (Number(body?.code) !== 0) throw new Error(`haoka_public_code_${body?.code}`);
      const items = Array.isArray(body?.data) ? body.data : [];
      for (const item of items) {
        const mapped = mapProduct(item, category);
        if (mapped.id && !out.has(mapped.id)) out.set(mapped.id, mapped);
      }
      total = Number(body?.count ?? body?.total ?? 0) || 0;
      if (!items.length || (total > 0 && page * PAGE_SIZE >= total)) break;
      if (page === MAX_PAGES) throw new Error("haoka_public_pagination_limit");
    }
  }
  return out;
}
