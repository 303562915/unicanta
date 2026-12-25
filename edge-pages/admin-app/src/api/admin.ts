import axios from "axios";
import useUserStore from "../stores/modules/user";
const client = axios.create({ baseURL: "/api/v1/admin/", timeout: 15000, headers: { "Content-Type": "application/json" } });
client.interceptors.request.use((config) => {
  const token = sessionStorage.getItem("canta_admin_token_v2");
  if (token) config.headers["X-Admin-Token"] = token;
  return config;
});
client.interceptors.response.use((response) => response, (error) => {
  if (error.response?.status === 401) {
    useUserStore().setToken("");
    if (window.location.hash !== "#/login") window.location.hash = "#/login";
  }
  const code = error.response?.data?.error || error.message || "请求失败";
  return Promise.reject(new Error(code === "rate_limited" ? "请求过于频繁，请稍后再试" : code));
});
const post = <T>(action: string, payload: Record<string, unknown> = {}) => client.post<T>(action, payload).then((r) => r.data);
export type Stats = { generated_at: string; cap: number; tables: Record<string, number | null>; uncovered?: string[] };
export type User = { id: string; name: string; model?: string; codename?: string; ip_region?: string; created_at?: string; last_seen_at?: string; banned?: boolean };
export type ContentItem = { id: string; title?: string; body?: string; author?: string; source?: string; hidden?: boolean; created_at?: string; post_id?: string; plan_id?: string };
export type AirportComment = { id: string; source: string; airport_id: string; airport_name?: string; airport_kind?: string; author?: string; author_id?: string; body?: string; created_at?: string; author_only?: boolean; hidden?: boolean };
export type AirportReviewAirport = { id: string; name: string; kind: string; comment_count: number };
export type AirportItem = { id: string; name: string; kind: string; url: string; subscribe_url?: string; summary?: string; author?: string; author_id?: string; approved?: boolean; detail_json?: string; has_subscription?: boolean; source?: string; created_at?: string; updated_at?: string; position?: number | null; agrees?: number; disagrees?: number };
export type SponsorClaim = { id: string; owner?: string; claimed_amount?: number; confirmed_amount?: number; name?: string; anonymous?: boolean; status: string; created_at?: string; payment_time?: string };
export const adminApi = {
  check: (token: string) => axios.post<boolean>("/api/v1/admin/check", { token }, { headers: { "Content-Type": "application/json" } }).then((r) => { if (r.data !== true) throw new Error("token 无效"); return true; }),
  stats: () => post<Stats>("stats"),
  users: (search = "") => post<User[]>("users", { p_search: search, p_limit: 50, p_offset: 0 }),
  userDetail: (id: string) => post<User & { device_keys?: string[]; credentials?: { kind: string; fingerprint_short: string }[] }>("user-detail", { p_user_id: id }),
  bans: () => post<any[]>("bans"),
  ban: (id: string, reason: string) => post("ban", { p_user_id: id, p_reason: reason }),
  unban: (id: string) => post("unban", { p_ban_id: id }),
  content: (domain: string, q = "") => post<ContentItem[]>("content", { domain, q, limit: 50, offset: 0 }),
  moderate: (domain: string, id: string, hidden: boolean) => post("content-moderate", { domain, id, hidden }),
  airportComments: (q = "", airportId = "") => post<AirportComment[]>("airport-comments", { q, airport_id: airportId, limit: 100, offset: 0 }),
  airportReviewAirports: () => post<AirportReviewAirport[]>("airport-review-airports"),
  setAirportCommentVisibility: (id: string, authorOnly: boolean) => post("airport-comment-visibility", { id, author_only: authorOnly }),
  airports: (q = "") => post<AirportItem[]>("airports", { q, limit: 500, offset: 0 }),
  saveAirport: (payload: Record<string, unknown>) => post<{ ok: boolean; id: string; created?: boolean }>("airport-save", payload),
  copyAirport: (id: string, name?: string) => post("airport-copy", { id, name }),
  saveAirportOrder: (ids: string[]) => post("airport-order", { ids }),
  setAirportApproval: (id: string, approved: boolean) => post("airport-approve", { id, approved }),
  setAirportVotes: (id: string, agrees: number, disagrees: number) => post("airport-votes-set", { id, agrees, disagrees }),
  airportCatalogSignups: () => post<Record<string, string>>("airport-catalog-signups"),
  sponsors: (status: string) => post<SponsorClaim[]>("sponsor-claims", { status }),
  reviewSponsor: (payload: Record<string, unknown>) => post("sponsor-claim-review", payload)
};
