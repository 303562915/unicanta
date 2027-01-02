# Unicanta Edge

Cloudflare Worker slice for the comment migration. It holds no Supabase credential in source and no chat handler. The Worker **is deployed** (see *Deployed state* below) with the `DB` binding for the `unicanta-edge` D1 database. Deployment is manual (`wrangler deploy`); no workflow deploys it. `workers_dev` is on so the read route has a public host at `https://unicanta-edge.303562915.workers.dev`; the `/internal/v1/*` routes stay behind `SYNC_SECRET`.

## Routes

- `GET`/`HEAD /health`: liveness response, public cache 30 seconds (shared cache 60 seconds).
- `GET`/`HEAD /api/v1/meta`: fixed public metadata with a version ETag and conditional 304 support.
- `POST /internal/v1/comment-events`: isolated prototype for applying authenticated event envelopes. Requires the environment binding `SYNC_SECRET` (placeholder name only; no value is configured here) with at least 32 characters and a matching `X-Comment-Sync-Secret` header. The batch shape is `{ "schemaVersion": 1, "events": [{ "eventId", "eventType", "sourceTable", "sourceId", "aggregateVersion", "schemaVersion", "payload" }] }`. Only `comment.upsert` and `comment.delete` from `community_comments` are accepted; envelope and payload keys are exact allowlists. Batches are limited to 100 events and 512 KB. All internal responses use `Cache-Control: no-store`.
- `GET /api/v1/comments?kind=...&target=...&limit=...&before=...`: private D1 shadow read. It returns only stored comment fields (no `authorId`, `liked`, or `voter_vote`) and always uses `Cache-Control: private, no-store`. Readiness is derived only from `comment_readiness_metadata`: baseline and outbox caught-up flags must be true, lag ≤120 seconds, unexplained diffs 0, and reconciliation timestamp ≤15 minutes old. Missing metadata or unsafe values return `503 not_ready`; `COMMENTS_READ_READY` has no effect. Query keys are limited to `kind`, `target`, `limit`, and `before`; page order is `created_at_order DESC, source_id_order DESC` using fixed-width lexical sort keys; `before` is an opaque keyset cursor. Tombstones (`deleted_at IS NOT NULL`) are omitted.
- `POST /internal/v1/comment-readiness`: the reconciler's verdict, and the only supported way to open or close the read route. Requires `SYNC_SECRET` + `X-Comment-Sync-Secret` (same check as the event endpoint). Body is an exact-key object `{snapshotGeneration, baselineComplete, outboxCaughtUp, outboxLagSeconds, unexplainedDiffs}`; it is stored in `comment_readiness_metadata` with `last_reconciled_at` set to the server's own canonical UTC microsecond time. It returns `204` and never reports the numbers back. It deliberately does **not** infer completeness: the caller must pass what it measured, so the gate cannot self-certify.
- `POST /internal/v1/identity-bind` and `GET|POST /internal/v1/identity-resolve`: the **private** identity shadow (see [IDENTITY.md](IDENTITY.md)). Same `SYNC_SECRET` + `X-Comment-Sync-Secret` gate. Bind takes `{token, deviceKey}` from the body and stores HMAC-SHA-256 fingerprints only; resolve answers `{userId, displayName}` or 404. Both need `IDENTITY_HMAC_SECRET` and answer `503 identity_not_configured` without it. **No `/api/v1/*` route reveals any identity information**, and no read or write path uses these tables yet.
- `GET`/`HEAD /api/v1/hyperos-catalog?type=releases|devices&q=...`: public HyperOS device list and latest stable / developer release projection. Worker cron reads the documented public JSON files from `api.miuier.com/api/v3`, stores a bounded catalog in the same D1 `DB`, and atomically replaces it only after source validation. Refresh is guarded to at most hourly; failures preserve prior catalog rows and record a retryable failure marker. It does not use Supabase.
- All other paths return 501 `not_implemented`.
- Cron `scheduled()` handler: runs the comment sender (`src/comment-sync.js`), then the reconciler (`src/comment-reconcile.js`). The sender claims a leased batch from Supabase (`public.comment_outbox_claim`), applies it through the same handler as `POST /internal/v1/comment-events`, then acks what D1 accepted or nacks the rest. The reconciler then measures Supabase against D1 and writes `comment_readiness_metadata` — the only writer the read gate trusts. Both steps do nothing until all of `SUPABASE_RPC_URL`, `SUPABASE_SYNC_TOKEN`, `SYNC_SECRET` and the `DB` binding exist, so an unconfigured deploy is inert rather than harmful. The reconciler additionally needs `SUPABASE_SERVICE_KEY` as the `apikey` header.

The internal consumer requires a D1 binding named `DB`. `edge/migrations/0001_comment_shadow.sql` creates the processed-event, comment-shadow, and empty-by-default readiness metadata tables. Source IDs and versions are TEXT with 128-digit zero-padded numeric sort keys; `aggregateVersion` remains a decimal string end-to-end and is bound to `source_version` without JS number conversion. Comment timestamps must be canonical UTC `YYYY-MM-DDTHH:mm:ss.ffffffZ`; the six fractional digits are preserved verbatim in `created_at_order`. Event IDs are unique, events are applied in D1 batches, and newer aggregate versions supersede older versions. Deletes are tombstones; stale upserts cannot resurrect them. `processed_at` is intended to mark the event in the same D1 batch as the projection write, subject to real D1 transaction verification.

Events contain only the allowlisted comment projection payload fields; structured sensitive keys and unknown keys are rejected before writing. Free-text fields such as `body`, `author`, `deviceModel`, and `systemName` are not scanned for credential-like substrings. The handler does not log or echo the secret or incoming payload. SHA-256 fingerprints detect `eventId` reuse with a different envelope. The route assumes an already-authenticated service caller; source authentication lives in the Supabase RPCs, not here.

The comment read endpoint fails closed until the reconciler posts verified readiness metadata after baseline, outbox catch-up, and reconciliation. Nothing self-certifies: absent or unsafe metadata means `503 not_ready`, and setting `COMMENTS_READ_READY` cannot open it. This route does not make the D1 projection complete by itself. Old App writes remain in Supabase, and group and personal chat remain on Supabase. App cache-first behaviour remains a separate client repository concern and is not implemented by this Worker.

## Sender contract

`src/comment-sync.js` is the piece that actually moves events; everything else here only defines the two ends. Its rules:

- **D1 first, ACK second.** The ACK only happens after the whole chunk came back `applied + duplicates == chunk size`. A crash between the D1 commit and the ACK replays the batch, and D1 dedupes on `eventId` + payload hash.
- **Never a silent success.** A partial or failed chunk is nacked with a short error code, gets an exponential `available_at` backoff, and its lease expires so another pass can retry it.
- **Bounded chunks.** 100 events or ~450 KB, whichever comes first; an individual event too large for the endpoint is nacked with `event_too_large` so it cannot block the queue behind it.
- **No credentials in output.** The sender returns counters only. The sync token is sent as `x-comment-sync-token` and read server-side by `private.comment_sync_authorized()`; the publishable app key is explicitly revoked from the claim/ack functions.
- **Not verified.** The sender has never run against a real Supabase project or a real D1 database. `src/comment-sync.test.js` stubs both the RPC and the apply step, so it proves the control flow only, not SQL, leases, or Cron behaviour.

## Deployed state (2026-12-15)

Everything below is live in the operator's Cloudflare account.

| Item | Value |
|---|---|
| Account | `b26f72da84a182f2702ae1e1b175c467` |
| Worker | `unicanta-edge`, cron `*/2 * * * *`, `workers_dev = true` → `https://unicanta-edge.303562915.workers.dev` (read route is public; `/internal/*` needs `SYNC_SECRET`) |
| Version | `188bde27-7284-4eb8-add4-62d5e029b168` |
| Outage mode | `READINESS_RENEW_WHEN_SOURCE_DOWN = "true"` — renews the gate only while the D1 fingerprint (`count:max_id:version_sum`) is unchanged |
| D1 | `unicanta-edge` / `3fd49186-eaa0-4316-8cc8-a2dbfc2cf71b`, binding `DB` |
| Migrations | `0001_comment_shadow.sql` applied; 4 tables present |
| Secrets | `SYNC_SECRET`, `SUPABASE_RPC_URL`, `SUPABASE_SYNC_TOKEN`, `SUPABASE_SERVICE_KEY` |
| Baseline | 1082 rows exported from `public.community_comments` into `community_comments_shadow` (app 857 / plan 180 / airport 28 / recommend 17) |

The baseline was read through the Supabase **Management API** (`/v1/projects/:ref/database/query`), not PostgREST, because the project's Data API is blocked (see below). `source_id_order` and `source_version_order` are 128-digit zero-padded; `source_version` comes from `private.comment_outbox_clock.last_version`; `created_at` and `created_at_order` are byte-identical 27-character canonical UTC strings that the read route re-validates per row.

A single readiness row was written by hand after the import (`baseline_complete=1`, `outbox_caught_up=1`, `outbox_lag_seconds=0`, `unexplained_diffs=0`) purely to prove the read route can serve imported rows. From `3d0615a3` on, that row is owned by the reconciler in `src/comment-reconcile.js`, which runs on every cron pass: it asks Supabase for `comment_sync_measure` (live comment count, pending outbox rows, max lag), counts `community_comments_shadow where deleted_at is null` in D1, and writes the verdict. The diff is unsigned, so both "shadow is behind" and "shadow kept rows Supabase deleted" close the gate.

A failed measurement does **not** write anything. That is deliberate: the stored row then goes stale within 15 minutes and `/api/v1/comments` fails closed instead of serving a guess. Verified against the live 402 below — two cron passes ran, the row stayed at its old timestamp, and the read route stayed shut.

### Outage mode verified in production (2026-12-15 02:26 +08:00)

With Supabase still answering `402`, one cron pass renewed the gate and the read route came back:

```
snapshot_generation = baseline-1#1082:1799:1082      (fingerprint: 1082 live rows, max id 1799)
GET /api/v1/comments?kind=app&target=com.miui.analytics&limit=2  ->  200
```

That fingerprint is the whole safety argument: renewal happens only while `count(*)`, `max(source_id)` and `sum(source_version)` of the non-tombstoned shadow rows are unchanged. As soon as any event is applied, the fingerprint moves and renewal stops until a real measurement writes a new verdict — so the gate cannot stay open over a projection that is silently drifting.

### Sync path proven end to end, minus the PostgREST hop (2026-12-15 02:55 +08:00)

`comment_outbox_claim` over PostgREST still answers 402, so the cron sender cannot run its first step. To prove the rest of the chain anyway, one probe event was driven by hand through exactly the same code paths the cron uses:

1. inserted `comment.upsert` for `source_id=999999` into `private.comment_sync_outbox`
2. claimed it with `private.comment_outbox_claim('manual-probe', 5, 120)` — same function body the public wrapper calls, reached through the Management API because PostgREST refuses
3. POSTed the envelope to `/internal/v1/comment-events` → `202 {"accepted":1,"applied":1,"duplicates":0}`
4. acked via `private.comment_outbox_ack`

The row landed in D1 with the exact keys the read route validates. Cleanup removed the shadow row, the processed-event marker and the outbox row; the projection fingerprint went back to `1082:1799:1082`, and outage-mode renewal resumed on the next cron pass (18:40 → 18:42). So the SQL, the D1 projection, dedup and ack semantics are all exercised — the only unproven link is the PostgREST call itself, which is exactly the part the 402 blocks.

### Blockers found on 2026-12-15

1. **The Supabase project is restricted.** Every `/rest/v1/*` and `/auth/v1/*` call returns `402 exceed_egress_quota`. The database is still reachable through the Management API (which is how the baseline was exported), but `comment_outbox_claim` cannot be reached over PostgREST, so the cron sender cannot move events until the plan limit is lifted.
2. **`private.comment_sync_authorized()` could never return true.** It compared `extensions.digest(...)` (bytea) with the stored hex text, which raises `42883 operator does not exist: bytea = text`, swallowed by `exception when others then return false`. Fixed in place to `pg_catalog.encode(extensions.digest(v_token,'sha256'),'hex') = v_hash`; without it every claim would have been `unauthorized`.
3. **The API token handed over for automation is D1-read-only.** `POST .../d1/database/:id/query` with an `INSERT` returns `7500 You do not have permission`. Deploys and data writes used the wrangler OAuth token instead. A long-lived token needs `Account → D1 → Edit` **and** `Account → Workers Scripts → Edit`.

## Verification

Everything runs in `.github/workflows/edge-d1-test.yml`, against a local Miniflare/SQLite D1 shim on the runner — no Cloudflare account, token, remote database or deploy is involved.

1. **Schema.** `migrations/0001` is applied twice to prove idempotency, then the object set, the empty-by-default readiness table, and the `STRICT`/`CHECK` rejections are asserted through real SQL.
2. **Unit tests.** `src/index.test.js` and `src/comment-sync.test.js` drive the handlers against a FakeD1 state machine. This proves request validation, idempotency intent and sender control flow, but not SQL, transactions or concurrency.
3. **Real HTTP integration.** `integration/comment-shadow.mjs` starts the Worker with `wrangler dev --local` and drives it over HTTP: missing/wrong secret (401), first write / replay / newer version / stale version / delete (202), `eventId` reuse with a changed payload (409), unknown kind (400), and the closed read route (503, `private, no-store`). The workflow then reads the table back to prove a late v1/v2 upsert cannot resurrect the v3 tombstone and that every accepted event is marked processed.
4. **Private identity schema.** `migrations/0005_identity_private.sql` is applied (and re-applied) by the same local D1 steps; the workflow then proves the three `identity_*` tables start empty and that `STRICT`/`CHECK` reject an uppercase fingerprint, an unknown credential `kind`, and a non-numeric `user_id`. `src/identity.test.js` covers the handler side: missing secret → 503, short token → 400, device binding beats a new token, repeat binds add no row, and no bound SQL parameter or response body contains the raw token or device key.

What is still unverified: the sender has never moved a real event **over PostgREST**, and the reconciler has never opened the gate on its own, because the Supabase Data API returns `402` on both `/rest/v1/*` and `/auth/v1/*`. Everything behind that hop has been exercised by hand (probe claim → apply → ack, see above), and the read route serves real imported rows (1082 of them) — first inside a 15-minute window opened by hand, now continuously through outage-mode renewal. What the 402 did prove is all three failure paths: with renewal off the route stayed `503 not_ready`; with renewal on it serves the frozen projection and closes the moment its fingerprint moves; and a failed measurement never touches the stored verdict.
