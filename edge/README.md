# Unicanta Edge starter

Minimal Cloudflare Worker skeleton. It deliberately has no Supabase binding, credentials, D1 binding, chat/comment handlers, or deployment workflow.

## Routes

- `GET /health` and `HEAD /health`: returns `{"status":"ok"}` with a short public cache policy (`max-age=30`, shared cache `s-maxage=60`).
- `GET /api/v1/meta`: returns fixed public metadata only: `service`, `apiVersion`, and `mode`. It does not read a source, Supabase, D1, R2, KV, identity, or private data. A fixed version ETag (`"unicanta-edge-meta-v1"`) is stable across requests; matching `If-None-Match` returns `304` with no body. Cache policy is `public, max-age=60, s-maxage=300, stale-while-revalidate=600`.
- `HEAD /api/v1/meta`: same metadata headers and ETag as GET, no body.
- Other methods on either endpoint: `405`, `Allow: GET, HEAD`, `Cache-Control: no-store`.
- Every other path: explicit `501 not_implemented`, `Cache-Control: no-store`.

Only `/health` and `/api/v1/meta` are cacheable. Metadata is static protocol information, not a source/database health check; cache freshness is bounded by the stated policy.

## Test plan

With Node.js and package dependencies already available, run `npm test` (or the package manager selected for this directory). Tests use Vitest and Worker Web APIs; they cover health and metadata responses/cache headers, metadata HEAD and conditional 304, unsupported methods, sensitive request headers, explicit unimplemented responses, and non-matching paths.

No dependency installation or test execution was performed for this starter slice. `npm run dev` and `npm run deploy` are provided as future local/deployment entry points, but this task did not run either command. There is no D1/R2/Queue binding yet.
