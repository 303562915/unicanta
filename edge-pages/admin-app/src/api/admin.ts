import axios from "axios";
import useUserStore from "../stores/modules/user";

const client = axios.create({ baseURL: "/api/v1/admin/", timeout: 15000, headers: { "Content-Type": "application/json" } });
client.interceptors.request.use((config) => {
  const token = sessionStorage.getItem("canta_admin_token_v2");
  if (token) config.headers["X-Admin-Token"] = token;
  return config;
});
client.interceptors.response.use((response) => response, async (error) => {
  if (error.response?.status === 401) {
    useUserStore().setToken("");
    if (window.location.hash !== "#/login") window.location.hash = "#/login";
  }
  let code: string = error.response?.data?.error || error.message || "请求失败";
  const data = error.response?.data;
  if (data instanceof Blob) {
    try {
      const text = await data.text();
      const parsed = JSON.parse(text) as { error?: string; message?: string };
      code = parsed.message || parsed.error || code;
    } catch { /* keep the original axios message */ }
  }
  return Promise.reject(new Error(code === "rate_limited" ? "请求过于频繁，请稍后再试" : code));
});
const post = <T>(action: string, payload: Record<string, unknown> = {}) => client.post<T>(action, payload).then((r) => r.data);

export type Stats = { generated_at: string; cap: number; tables: Record<string, number | null>; uncovered?: string[] };
export type User = { id: string; name: string; model?: string; codename?: string; ip_region?: string; created_at?: string; last_seen_at?: string; banned?: boolean };
export type ContentItem = { id: string; title?: string; body?: string; author?: string; author_id?: string; source?: string; hidden?: boolean; created_at?: string; post_id?: string; plan_id?: string; domain?: string; extra?: Record<string, unknown> };
export type AirportComment = { id: string; source: string; airport_id: string; airport_name?: string; airport_kind?: string; author?: string; author_id?: string; body?: string; created_at?: string; author_only?: boolean; hidden?: boolean };
export type AirportReviewAirport = { id: string; name: string; kind: string; comment_count: number };
export type AirportItem = { id: string; name: string; kind: string; url: string; subscribe_url?: string; summary?: string; author?: string; author_id?: string; approved?: boolean; detail_json?: string; has_subscription?: boolean; source?: string; created_at?: string; updated_at?: string; position?: number | null; agrees?: number; disagrees?: number; reason?: string; actor?: string; archived_at?: string };
export type CrowdAirport = { id: string; name: string; url: string; summary: string; share: string; author: string; author_id: string; target: number; status: "open" | "funded" | "closed"; created_at: string; updated_at: string; period: string; total_price: number | null; details: string; group_id: string; joined: number; archived: boolean; archive_reason?: string; archived_at?: string };
export type SponsorClaim = { id: string; owner?: string; claimed_amount?: number; confirmed_amount?: number; name?: string; anonymous?: boolean; status: string; created_at?: string; payment_time?: string; reviewed_at?: string };
export type PromotionAmbassadorLevel = 1 | 2 | 3;
export type PromotionAmbassadorStatus = "pending" | "approved" | "rejected";
export type PromotionAmbassadorClaim = {
  id: string;
  owner: string;
  name: string;
  platform: "coolapk" | "bilibili" | "douyin" | "other";
  post_url: string;
  evidence_url: string;
  views: number;
  favorites: number;
  likes: number;
  note: string;
  status: PromotionAmbassadorStatus;
  requested_level: PromotionAmbassadorLevel;
  reviewed_level: PromotionAmbassadorLevel | null;
  review_note: string | null;
  created_at: string;
  reviewed_at: string | null;
  reviewer: string | null;
};
export type PromotionAmbassadorReviewRequest =
  | { id: string | number; action: "approve"; level: PromotionAmbassadorLevel; note?: string }
  | { id: string | number; action: "reject"; note: string };
export type PromotionAmbassadorReviewResult = { ok: boolean; id: string; status: "approved" | "rejected"; level: PromotionAmbassadorLevel | null; title: string; reviewed_at: string };
export type PageRequest = { q?: string; limit?: number; offset?: number; from?: string; to?: string; status?: string };
export type PageResult<T> = { items: T[]; total: number; limit: number; offset: number; has_more: boolean };
export type ResearchApplication = { id: string; owner: string; display_name: string | null; created_at: string };
export type ResearchDetail = { id: string; apps: Array<{ name: string; packageName: string }> };
export type ResearchDecision = "approve" | "reject";
export type ResearchEntryConfig = { restricted: boolean; updated_at: string | null };
export type BugReportStatus = "pending" | "accepted" | "fixed" | "rejected";
export type BugReportDeletedScope = "active" | "deleted" | "all";
export type BugReport = {
  id: string;
  user_id: string;
  title: string;
  body: string;
  images: string[];
  status: BugReportStatus;
  created_at: string;
  updated_at: string;
  deleted_at: string | null;
  permanent_deleting_at: string | null;
  replies: BugReportReply[];
};
export type BugReportReply = {
  id: string;
  authorType: "admin" | "user";
  authorName: string;
  body: string;
  createdAt: string;
};
export type DashboardData = {
  generated_at: string; range: string | { from: string; to: string };
  cards: Array<{ key: string; label: string; value: number | string | null; available: boolean; note?: string; capped?: boolean }>;
  queues: Array<{ key: string; label: string; count: number | null; route: string }>;
  trend: Array<{ day: string; users: number; posts: number; comments: number; reviews: number }>;
  recent_audit: AuditRecord[]; sources: Array<Record<string, unknown>>;
  discovery_sources: {
    available: boolean;
    total: number;
    valid: number;
    skipped: number;
    links: number;
    items: Array<{ source: string; count: number; links: number }>;
    recent_links: Array<{ id: string; source: string; source_link: string; created_at: string }>;
    recent_links_available: boolean;
  };
};
export type AuditRecord = { id: string | number; action: string; domain: string; target_id?: string | number; actor?: string; role?: string; result: string; reason?: string; before_json?: string; after_json?: string; created_at: string };
export type AdminMe = { role: string; actor: string; hash_short: string };
export type AdminRow = Record<string, unknown>;
export type AdminActionName = keyof AdminActionPayloads;
export type AdminRowAction = {
  label: string | ((row: AdminRow) => string);
  action?: AdminActionName;
  to?: (row: AdminRow, context: { contextId?: string }) => string;
  dangerous?: boolean;
  when?: (row: AdminRow) => boolean;
  fields?: AdminActionField[] | ((row: AdminRow) => AdminActionField[]);
  payload?: (row: AdminRow, context: { contextId?: string }) => Record<string, unknown>;
  confirm?: string | ((row: AdminRow) => string);
};
export type AdminViewSpec = { label: string; action: AdminActionName; defaults?: Record<string, unknown>; detailAction?: AdminActionName; statusOptions?: Array<{ label: string; value: string }>; extraFilters?: Array<{ key: string; label: string; placeholder?: string; options?: Array<{ label: string; value: string }> }>; rowActions?: AdminRowAction[] };
export type AdminActionField = {
  key: string;
  label?: string;
  type?: "text" | "textarea" | "number" | "select" | "switch" | "datetime";
  options?: Array<{ label: string; value: string | number | boolean }>;
  required?: boolean;
  multiple?: boolean;
  allowCreate?: boolean;
  placeholder?: string;
  min?: number;
  max?: number;
  step?: number;
};
export type AdminActionSpec = { label: string; action: AdminActionName; defaults?: Record<string, unknown>; fields?: AdminActionField[]; dangerous?: boolean; readOnly?: boolean; export?: boolean };
export type AdminActionPayloads = {
  dashboard: { range: "day" | "week" | "month" | "custom"; from?: string; to?: string };
  "users-v2": PageRequest & { banned?: string; has_fix?: string; model?: string; codename?: string; rom?: string; region?: string; sort?: string; active_from?: string; active_to?: string };
  "user-detail-v2": { id: string | number };
  "user-note-save": { user_id: string | number; note: string; tags?: string[] };
  "user-title-grant": { user_id: string | number; title: string };
  "user-titles-save": { user_id: string | number; title_grants: string[] };
  "bans-v2": PageRequest & { kind?: string; reason?: string };
  "ban-v2": { user_id: string | number; kinds?: string[]; reason: string };
  "unban-v2": { id: string | number; kind?: string; include_fingerprints?: boolean };
  "airports-v2": PageRequest & { kind?: string; approved?: string; has_subscription?: string; has_invite?: string; source?: string; sort?: string };
  "crowd-airports-v2": PageRequest & { status?: string; archived?: string; sort?: string };
  "crowd-airport-save": { id: string | number; name: string; url: string; share: string; summary: string; target: number; status: string; period: string; total_price: number | null; details: string };
  "crowd-airport-archive": { id: string | number; reason: string };
  "crowd-airport-restore": { id: string | number; reason?: string };
  "airports-archived": PageRequest;
  "airport-soft-delete": { id: string | number; reason: string };
  "airport-restore": { id: string | number; reason?: string };
  "airport-detail": { id: string | number };
  "airport-comments-v2": PageRequest & { airport_id?: string; kind?: string; author?: string; author_id?: string; visibility?: string; source?: string; sort?: string };
  "airport-comment-detail": { id: string | number };
  "airport-review-airports-v2": PageRequest & { kind?: string };
  "airport-comment-visibility-v2": { id: string; visibility: "author_only" | "public" | "hidden"; reason?: string };
  "airport-comment-history": { id: string };
  "research-applications": PageRequest;
  "research-application-detail": { id: string };
  "research-application-review": { id: string; action: ResearchDecision };
  "research-entry-config": Record<string, never>;
  "research-entry-config-save": { restricted: boolean };
  "audit-log": PageRequest & { domain?: string; action?: string; actor?: string; target_id?: string; result?: string };
  "audit-detail": { id: string | number }; "audit-stats": { from?: string; to?: string }; "admin-me": Record<string, never>;
  "content-list": PageRequest & { domain: string; source?: string; author_id?: string };
  "content-detail": { domain: string; id: string | number }; "content-context": { domain: string; id: string | number };
  "content-moderate": { domain: string; id: string | number; hidden: boolean; reason?: string };
  "bug-reports-list": PageRequest & { status?: BugReportStatus | "all"; deleted?: BugReportDeletedScope };
  "bug-report-detail": { id: string };
  "bug-report-status": { id: string; status: BugReportStatus; expected_status: BugReportStatus };
  "bug-report-reply": { id: string; body: string };
  "bug-report-soft-delete": { id: string };
  "bug-report-restore": { id: string };
  "bug-report-permanent-delete": { id: string };
  "comment-reports-v2": PageRequest & { kind?: string };
  "comment-report-detail": { id: string | number };
  "comment-report-action": { id: string | number; action: "approve" | "delete_comment" | "revoke" | "delete_report"; reason?: string };
  "shared-plans": PageRequest & { author_id?: string };
  "shared-plan-detail": { id: string | number }; "shared-plan-comments": PageRequest & { plan_id?: string; domain?: string };
  "shared-plan-moderate": { id: string | number; hidden: boolean; reason: string };
  "shared-plan-comment-moderate": { id: string | number; hidden: boolean; reason: string };
  "chat-groups": PageRequest; "chat-group-detail": { id: string | number };
  "chat-group-members": PageRequest & { id: string | number }; "chat-messages": PageRequest & { group_id: string | number };
  "chat-group-update": { id: string | number; title?: string; announcement?: string; allow_image?: boolean; intro?: string };
  "chat-message-moderate": { id: string | number; removed: boolean; reason: string };
  "chat-member-remove": { conversation_id: string | number; member: string | number; reason: string };
  "chat-member-restore": { removal_id: string | number; reason?: string };
  "recommend-catalog": { q?: string; category?: string; status?: string };
  "recommend-catalog-save": { payload: { version?: number; updated?: string; apps: AdminRow[] }; note?: string };
  "recommend-catalog-delete": { id: string | number };
  "recommend-catalog-history": PageRequest;
  "recommend-catalog-rollback": { version_id: string | number; note?: string };
  "recommend-suggestions": PageRequest & { category?: string };
  "recommend-suggestion-detail": { id: string | number };
  "recommend-suggestion-review": { id: string | number; action: "approve" | "reject" | "merge" | "reopen"; reason?: string; merged_into?: string | number };
  "fixes-description": PageRequest & { pkg?: string }; "fixes-level": PageRequest & { pkg?: string };
  "fixes-packages": PageRequest & { pkg?: string }; "fixes-level-ballots": PageRequest & { pkg?: string };
  "fix-review": { domain: "description" | "level" | "package"; id: string | number; action: "approve" | "reject" | "reopen"; reason?: string };
  "sponsor-claims-v2": PageRequest & { min_amount?: number; max_amount?: number };
  "sponsor-claim-detail": { id: string | number };
  "sponsor-claim-review-v2": { id: string | number; action: "approve" | "reject"; confirmed_amount?: number; payment_time?: string; note?: string };
  "promotion-ambassador-claims": PageRequest & { id?: string | number };
  "promotion-ambassador-review": PromotionAmbassadorReviewRequest;
  "sponsor-claim-reopen": { id: string | number; reason: string };
  "sponsor-entries": PageRequest & { kind?: string; hidden?: boolean; anonymous?: boolean; min_amount?: number; max_amount?: number };
  "sponsor-entry-detail": { id: string | number };
  "sponsor-entry-update": { id: string | number; name?: string; amount_yuan?: number; note?: string; anonymous?: boolean; hidden?: boolean };
  "sponsor-entry-delete": { id: string | number };
  "points-accounts": PageRequest & { min_balance?: number; max_balance?: number };
  "points-ledger": PageRequest & { user_id?: string; reason?: string };
  "points-checkins": PageRequest & { user_id?: string };
  "points-offers": PageRequest & { active?: boolean; kind?: string; seller_id?: string };
  "points-offer-save": { id?: string | number; title: string; detail?: string; price: number; stock: number; kind: string; seller?: string; seller_id?: string; active?: boolean };
  "points-offer-toggle": { id: string | number; active: boolean; reason?: string };
  "points-orders": PageRequest & { kind?: string; buyer?: string; seller_id?: string };
  "points-order-update": { id: string | number; status: string; reason: string };
  "points-codes": PageRequest & { offer_id?: string };
  "points-codes-import": { offer_id: string | number; codes: string[]; reason?: string };
  "points-codes-void": { id: string | number; reason: string };
  "points-adjust": { user_id: string | number; delta: number; reason: string; idempotency_key: string };
  "hyperos-metadata": Record<string, never>; "hyperos-releases": PageRequest & { release_type?: string; region?: string; codename?: string };
  "hyperos-devices": PageRequest & { brand?: string }; "hyperos-reviews": PageRequest & { target_type?: string; rating?: number; hidden?: boolean };
  "hyperos-review-moderate": { id: string | number; hidden: boolean; reason: string };
  "hyperos-topics": PageRequest & { user_id?: string }; "hyperos-subscriptions": PageRequest & { enabled?: boolean };
  "diagnostics-list": PageRequest & { domain: string; canta_version?: string; model?: string; stage?: string; outcome?: string; code?: string };
  "diagnostics-detail": { domain: string; id: string | number }; "diagnostics-summary": { domain?: string; from?: string; to?: string };
  "diagnostics-note-save": { domain: string; id: string | number; status: string; note: string };
  "release-info": Record<string, never>; "system-config": PageRequest & { published?: boolean | string };
  "system-config-history": PageRequest & { key: string };
  "system-config-save": { key: string; value: unknown; description?: string; note?: string };
  "system-config-publish": { key: string; published: boolean; note?: string };
  "system-config-rollback": { key: string; version_id: string | number; note?: string };
  "config-inventory": Record<string, never>;
  "access-list": PageRequest; "access-roles": Record<string, never>;
  "access-create": { label: string; token_sha256: string; role: string };
  "access-revoke": { token_sha256: string }; "access-role-set": { token_sha256: string; role: string };
  "tools-export": { domain: string; format: "csv" | "json"; q?: string; status?: string; from?: string; to?: string; content_domain?: string; [key: string]: unknown };
  "tools-batch-preview": { action: string; items: Array<{ domain: string; id: string | number }> };
  "tools-batch": { action: string; items: Array<{ domain: string; id: string | number }>; reason: string };
  "tools-quality": Record<string, never>; "tools-quality-fix": { check: string; dry_run: boolean; reason?: string };
};

export function adminPost<T>(action: AdminActionName, payload: Record<string, unknown> = {}): Promise<T> {
  return post<T>(action, payload);
}
export async function adminExport(payload: AdminActionPayloads["tools-export"]): Promise<void> {
  const response = await client.post<Blob>("tools-export", payload, { responseType: "blob" });
  const url = URL.createObjectURL(response.data);
  try {
    const anchor = document.createElement("a");
    anchor.href = url;
    const disposition = String(response.headers?.["content-disposition"] || "");
    const matched = /filename="?([^";]+)"?/i.exec(disposition);
    anchor.download = matched?.[1] || `unicanta-${payload.domain}-${new Date().toISOString().slice(0, 10)}.${payload.format}`;
    anchor.click();
  } finally { URL.revokeObjectURL(url); }
}

export const adminApi = {
  check: (token: string) => axios.post<boolean>("/api/v1/admin/check", { token }, { headers: { "Content-Type": "application/json" } }).then((r) => { if (r.data !== true) throw new Error("token 无效"); return true; }),
  stats: () => post<Stats>("stats"),
  users: (search = "") => post<User[]>("users", { p_search: search, p_limit: 50, p_offset: 0 }),
  userDetail: (id: string) => post<User & { device_keys?: string[]; credentials?: { kind: string; fingerprint_short: string }[] }>("user-detail", { p_user_id: id }),
  bans: () => post<AdminRow[]>("bans"),
  ban: (id: string, reason: string) => post<{ ok: boolean }>("ban", { p_user_id: id, p_reason: reason }),
  unban: (id: string) => post<{ ok: boolean }>("unban", { p_ban_id: id }),
  content: (domain: string, q = "") => post<ContentItem[]>("content", { domain, q, limit: 50, offset: 0 }),
  moderate: (domain: string, id: string, hidden: boolean) => post<{ ok: boolean }>("content-moderate", { domain, id, hidden }),
  airportComments: (q = "", airportId = "") => post<AirportComment[]>("airport-comments", { q, airport_id: airportId, limit: 100, offset: 0 }),
  airportReviewAirports: () => post<AirportReviewAirport[]>("airport-review-airports"),
  setAirportCommentVisibility: (id: string, authorOnly: boolean) => post<{ ok: boolean }>("airport-comment-visibility", { id, author_only: authorOnly }),
  airports: (q = "") => post<AirportItem[]>("airports", { q, limit: 500, offset: 0 }),
  saveAirport: (payload: Record<string, unknown>) => post<{ ok: boolean; id: string; created?: boolean }>("airport-save", payload),
  copyAirport: (id: string, name?: string) => post<{ ok: boolean }>("airport-copy", { id, name }),
  saveAirportOrder: (ids: string[]) => post<{ ok: boolean }>("airport-order", { ids }),
  setAirportApproval: (id: string, approved: boolean) => post<{ ok: boolean }>("airport-approve", { id, approved }),
  setAirportVotes: (id: string, agrees: number, disagrees: number) => post<{ ok: boolean }>("airport-votes-set", { id, agrees, disagrees }),
  airportCatalogSignups: () => post<Record<string, string>>("airport-catalog-signups"),
  sponsors: (status: string) => post<SponsorClaim[]>("sponsor-claims", { status }),
  reviewSponsor: (payload: Record<string, unknown>) => post<{ ok: boolean }>("sponsor-claim-review", payload)
};
