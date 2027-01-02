const API_BASE = "https://haokaapi.lot-ml.com";
const WEB_BASE = "https://haoka.lot-ml.com";
const PAGE_SIZE = 20;
const MAX_PAGES = 40;
const MAX_SUBREQUESTS = 40;
const OCR_URL = "https://api.ocr.space/parse/image";

async function trackedFetch(requestState, url, options) {
  requestState.count++;
  if (requestState.count > MAX_SUBREQUESTS) throw new Error("haoka_private_request_limit");
  try {
    return await fetch(url, options);
  } catch {
    throw new Error("haoka_private_network");
  }
}

function query(params) {
  return Object.entries(params)
    .map(([key, value]) => `${encodeURIComponent(key)}=${encodeURIComponent(String(value))}`)
    .join("&");
}

function jwtExpiry(token) {
  try {
    const part = String(token).split(".")[1];
    if (!part) return 0;
    const padded = part.replace(/-/g, "+").replace(/_/g, "/") + "=".repeat((4 - part.length % 4) % 4);
    const payload = JSON.parse(atob(padded));
    return Number(payload?.exp) || 0;
  } catch {
    return 0;
  }
}

async function readToken(env) {
  try {
    const row = await env.DB.prepare(
      "SELECT token, expires_at FROM haoka_private_auth WHERE id = 1",
    ).first();
    const token = String(row?.token || "").trim();
    const expires = Number(row?.expires_at || 0);
    if (token && expires > Math.floor(Date.now() / 1000) + 300) return token;
  } catch {
    // The migration may not have run yet; login will fail closed and keep the old snapshot.
  }
  return "";
}

async function saveToken(env, token, expiresAt) {
  await env.DB.prepare(
    `INSERT INTO haoka_private_auth (id, token, expires_at, updated_at)
     VALUES (1,?,?,?)
     ON CONFLICT(id) DO UPDATE SET token=excluded.token, expires_at=excluded.expires_at, updated_at=excluded.updated_at`,
  ).bind(token, expiresAt, new Date().toISOString()).run();
}

async function captchaCode(env, requestState) {
  if (!env.OCR_SPACE_API_KEY) throw new Error("haoka_ocr_not_configured");
  const response = await trackedFetch(requestState, `${API_BASE}/api/User/ImgCode`, {
    headers: {
      Accept: "application/json",
      Referer: `${WEB_BASE}/login.html`,
      "User-Agent": "Canta/private-haoka",
    },
  });
  if (!response.ok) throw new Error(`haoka_captcha_http_${response.status}`);
  const body = await response.json();
  if (Number(body?.code) !== 0 || !body?.data) throw new Error("haoka_captcha_unavailable");
  const raw = String(body.data);
  const base64 = raw.includes(",") ? raw.slice(raw.indexOf(",") + 1) : raw;
  const bytes = Uint8Array.from(atob(base64), (char) => char.charCodeAt(0));
  const form = new FormData();
  form.append("apikey", String(env.OCR_SPACE_API_KEY));
  form.append("language", "eng");
  form.append("isOverlayRequired", "false");
  form.append("scale", "true");
  form.append("OCREngine", "2");
  form.append("file", new Blob([bytes], { type: "image/png" }), "captcha.png");
  const ocrResponse = await trackedFetch(requestState, OCR_URL, { method: "POST", body: form });
  if (!ocrResponse.ok) throw new Error(`haoka_ocr_http_${ocrResponse.status}`);
  const ocr = await ocrResponse.json();
  if (ocr?.IsErroredOnProcessing) throw new Error("haoka_captcha_ocr_failed");
  const rawText = String(ocr?.ParsedResults?.[0]?.ParsedText || "");
  const lines = rawText.split(/\r?\n/).map((line) => line.trim()).filter(Boolean);
  const candidate = lines.filter((line) => !line.startsWith("[Note:")).pop() || rawText;
  // OCR often renders the letter X as a multiplication sign; the captcha itself is 4 chars.
  const text = candidate.replace(/[×✕✖]/g, "X").replace(/[^A-Za-z0-9]/g, "");
  if (!/^[A-Za-z0-9]{4,8}$/.test(text)) throw new Error("haoka_captcha_ocr_failed");
  return text;
}

async function login(env, requestState) {
  if (!env.HAOKA_USER || !env.HAOKA_PASSWORD) throw new Error("haoka_private_credentials_missing");
  let lastError = "haoka_private_login_failed";
  for (let attempt = 0; attempt < 5; attempt++) {
    try {
      const code = await captchaCode(env, requestState);
      const response = await trackedFetch(requestState, `${API_BASE}/api/User/Login`, {
        method: "POST",
        headers: {
          Accept: "application/json",
          "Content-Type": "application/json",
          Origin: WEB_BASE,
          Referer: `${WEB_BASE}/login.html`,
          "User-Agent": "Canta/private-haoka",
        },
        body: JSON.stringify({
          UserName: String(env.HAOKA_USER),
          PassWord: String(env.HAOKA_PASSWORD),
          Code: code,
        }),
      });
      if (!response.ok) throw new Error(`haoka_private_login_http_${response.status}`);
      const body = await response.json();
      if (Number(body?.code) === 0 && body?.data?.token) {
        const token = String(body.data.token);
        const expires = jwtExpiry(token) || Math.floor(Date.now() / 1000) + 6 * 24 * 60 * 60;
        try {
          await saveToken(env, token, expires);
        } catch {
          throw new Error("haoka_private_session_store_failed");
        }
        return token;
      }
      lastError = "haoka_private_login_rejected";
    } catch (error) {
      lastError = String(error?.message || "haoka_private_login_failed").startsWith("haoka_")
        ? String(error.message)
        : "haoka_private_login_failed";
    }
  }
  throw new Error(lastError);
}

async function apiGet(env, token, path, requestState) {
  const response = await trackedFetch(requestState, `${API_BASE}/${path}`, {
    headers: {
      Accept: "application/json",
      Authorization: `bearer ${token}`,
      Origin: WEB_BASE,
      Referer: `${WEB_BASE}/view/project/pro_list.html`,
      "User-Agent": "Canta/private-haoka",
    },
  });
  if (response.status === 401) return { unauthorized: true };
  if (!response.ok) throw new Error(`haoka_private_http_${response.status}`);
  const body = await response.json();
  if (Number(body?.code) !== 0) throw new Error(`haoka_private_code_${body?.code}`);
  return { body };
}

async function fetchCategory(env, tokenState, isKuan, requestState) {
  let total = null;
  let received = 0;
  const ids = new Set();
  const products = new Map();
  for (let page = 1; page <= MAX_PAGES; page++) {
    let result = null;
    for (let retry = 0; retry < 2; retry++) {
      result = await apiGet(
        env,
        tokenState.value,
        `api/Products/Query?${query({
          OnShop: "true",
          IsKuan: String(isKuan),
          page,
          limit: PAGE_SIZE,
        })}`,
        requestState,
      );
      if (!result.unauthorized) break;
      if (retry === 0) tokenState.value = await login(env, requestState);
    }
    if (!result || result.unauthorized) throw new Error("haoka_private_unauthorized");
    const body = result.body;
    const items = Array.isArray(body?.data) ? body.data : null;
    const reported = Number(body?.count);
    if (!items || !Number.isFinite(reported) || reported < 0) throw new Error("haoka_private_bad_response");
    if (items.length > PAGE_SIZE) throw new Error("haoka_private_page_too_large");
    if (total === null) total = reported;
    else if (total !== reported) throw new Error("haoka_private_count_changed");
    received += items.length;
    for (const item of items) {
      const id = String(item?.productIDStr || item?.productID || "").trim();
      if (!id || id.length > 160) throw new Error("haoka_private_bad_product");
      ids.add(id);
      if (!products.has(id)) {
        products.set(id, {
          id,
          name: String(item?.productName || "").trim().slice(0, 240),
          isp: String(item?.operator || "").trim().slice(0, 40),
          image: String(item?.mainPic || "").trim().slice(0, 500),
          commissionAmount: Number(item?.sPrice) || 0,
          commissionText: String(item?.sPriceRead || "").trim().slice(0, 80),
          commissionType: String(item?.backMoneyType || "").trim().slice(0, 40),
          maxMoney: Number(item?.maxMoney) || 0,
          tags: String(item?.keyWords || "").trim().slice(0, 240),
          age1: Number(item?.age1) || 0,
          age2: Number(item?.age2) || 0,
          area: String(item?.area || "").trim().slice(0, 120),
          disableArea: String(item?.disableArea || "").trim().slice(0, 240),
          publicTime: String(item?.publicTime || item?.createTime || "").trim().slice(0, 40),
          category: isKuan ? "broadband" : "mobile",
        });
      }
    }
    if (items.length === 0) {
      if (page * PAGE_SIZE < total) throw new Error("haoka_private_empty_page");
      break;
    }
    if (page * PAGE_SIZE >= total) break;
    if (page === MAX_PAGES) throw new Error("haoka_private_pagination_limit");
  }
  if (received !== total || ids.size !== total) throw new Error("haoka_private_incomplete");
  if (!ids.size) throw new Error("haoka_private_empty_category");
  return { ids: [...ids], products: [...products.values()] };
}

async function fetchNewProducts(env, tokenState, requestState) {
  let result = await apiGet(env, tokenState.value, "api/Products/NewProduct?page=1&limit=20", requestState);
  if (result.unauthorized) {
    tokenState.value = await login(env, requestState);
    result = await apiGet(env, tokenState.value, "api/Products/NewProduct?page=1&limit=20", requestState);
  }
  if (result.unauthorized) throw new Error("haoka_private_unauthorized");
  const items = Array.isArray(result.body?.data) ? result.body.data : [];
  return items.map((item) => ({
    id: String(item?.productIDStr || item?.productID || "").trim(),
    name: String(item?.productName || "").trim().slice(0, 240),
    category: Number(item?.isNewKuan) === 1 ? "broadband" : "mobile",
    createdAt: String(item?.publicTime || item?.createTime || "").trim(),
  })).filter((item) => item.id);
}

/** Fetch the logged-in agent's own on-sale catalog (mobile and broadband) from the private backend. */
export async function fetchPrivateCatalog(env) {
  if (!env.HAOKA_USER || !env.HAOKA_PASSWORD) throw new Error("haoka_private_credentials_missing");
  const requestState = { count: 0 };
  const tokenState = { value: await readToken(env) };
  if (!tokenState.value) tokenState.value = await login(env, requestState);
  const mobile = await fetchCategory(env, tokenState, 0, requestState);
  const broadband = await fetchCategory(env, tokenState, 1, requestState);
  const newProducts = await fetchNewProducts(env, tokenState, requestState);
  const products = new Map();
  for (const item of [...mobile.products, ...broadband.products]) {
    if (!products.has(item.id)) products.set(item.id, item);
  }
  return {
    products: [...products.values()],
    categories: { mobile: mobile.ids, broadband: broadband.ids },
    newProducts,
  };
}
