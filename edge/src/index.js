import { applyCommentEvents } from "./comment-events.js";
import { readComments } from "./comment-read.js";
import { writeReadiness } from "./comment-readiness.js";
import { handleScheduled } from "./comment-sync.js";

const HEALTH_HEADERS = {
  "Cache-Control": "public, max-age=30, s-maxage=60",
  "Content-Type": "application/json; charset=utf-8",
  "X-Content-Type-Options": "nosniff",
};

const NO_STORE_HEADERS = {
  "Cache-Control": "no-store",
  "Content-Type": "application/json; charset=utf-8",
  "X-Content-Type-Options": "nosniff",
};

const META_BODY = JSON.stringify({
  service: "unicanta-edge",
  apiVersion: 1,
  mode: "metadata",
});
const META_ETAG = '"unicanta-edge-meta-v1"';
const META_HEADERS = {
  "Cache-Control": "public, max-age=60, s-maxage=300, stale-while-revalidate=600",
  "Content-Type": "application/json; charset=utf-8",
  ETag: META_ETAG,
  "X-Content-Type-Options": "nosniff",
};

function ifNoneMatchMatches(header, etag) {
  if (!header) return false;
  return header.split(",").some((candidate) => {
    const tag = candidate.trim();
    return tag === "*" || tag === etag || tag === `W/${etag}`;
  });
}

function jsonResponse(body, status, headers) {
  return new Response(JSON.stringify(body), { status, headers });
}

export default {
  async fetch(request, env = {}) {
    const url = new URL(request.url);

    if (url.pathname === "/internal/v1/comment-events") {
      return applyCommentEvents(request, env);
    }

    // The reconciler's verdict: the only supported way to open or close the read route.
    if (url.pathname === "/internal/v1/comment-readiness") {
      return writeReadiness(request, env);
    }

    if (url.pathname === "/health") {
      if (request.method !== "GET" && request.method !== "HEAD") {
        return jsonResponse({ error: "method_not_allowed" }, 405, {
          ...NO_STORE_HEADERS,
          Allow: "GET, HEAD",
        });
      }

      return new Response(request.method === "HEAD" ? null : JSON.stringify({ status: "ok" }), {
        status: 200,
        headers: HEALTH_HEADERS,
      });
    }

    if (url.pathname === "/api/v1/comments") {
      return readComments(request, env);
    }

    if (url.pathname === "/api/v1/meta") {
      if (request.method !== "GET" && request.method !== "HEAD") {
        return jsonResponse({ error: "method_not_allowed" }, 405, {
          ...NO_STORE_HEADERS,
          Allow: "GET, HEAD",
        });
      }

      if (ifNoneMatchMatches(request.headers.get("If-None-Match"), META_ETAG)) {
        return new Response(null, { status: 304, headers: META_HEADERS });
      }

      return new Response(request.method === "HEAD" ? null : META_BODY, {
        status: 200,
        headers: META_HEADERS,
      });
    }

    return jsonResponse(
      { error: "not_implemented", message: "This API route is not implemented." },
      501,
      NO_STORE_HEADERS,
    );
  },

  // Cron entry point: pull leased comment events from Supabase, apply to D1, ack. See comment-sync.js.
  async scheduled(controller, env, ctx) {
    return handleScheduled(controller, env, ctx);
  },
};
