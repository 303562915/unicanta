# Unicanta Edge

Cloudflare Worker slice for the comment migration. It holds no Supabase credential, no chat handler, and no deployment workflow; the Worker is **not deployed**. `wrangler.jsonc` does carry the `DB` binding for the `unicanta-edge` D1 database, because migrations have already been applied to it.

## Routes

- `GET`/`HEAD /health`: liveness response, public cache 30 seconds (shared cache 60 seconds).
- `GET`/`HEAD /api/v1/meta`: fixed public metadata with a version ETag and conditional 304 support.
- `POST /internal/v1/comment-events`: isolated prototype for applying authenticated event envelopes. Requires the environment binding `SYNC_SECRET` (placeholder name only; no value is configured here) with at least 32 characters and a matching `X-Comment-Sync-Secret` header. The batch shape is `{ "schemaVersion": 1, "events": [{ "eventId", "eventType", "sourceTable", "sourceId", "aggregateVersion", "schemaVersion", "payload" }] }`. Only `comment.upsert` and `comment.delete` from `community_comments` are accepted; envelope and payload keys are exact allowlists. Batches are limited to 100 events and 512 KB. All internal responses use `Cache-Control: no-store`.
- `GET /api/v1/comments?kind=...&target=...&limit=...&before=...`: private D1 shadow read. It returns only stored comment fields (no `authorId`, `liked`, or `voter_vote`) and always uses `Cache-Control: private, no-store`. Readiness is derived only from `comment_readiness_metadata`: baseline and outbox caught-up flags must be true, lag ≤120 seconds, unexplained diffs 0, and reconciliation timestamp ≤15 minutes old. Missing metadata or unsafe values return `503 not_ready`; `COMMENTS_READ_READY` has no effect. Query keys are limited to `kind`, `target`, `limit`, and `before`; page order is `created_at_order DESC, source_id_order DESC` using fixed-width lexical sort keys; `before` is an opaque keyset cursor. Tombstones (`deleted_at IS NOT NULL`) are omitted.
- `POST /internal/v1/comment-readiness`: the reconciler's verdict, and the only supported way to open or close the read route. Requires `SYNC_SECRET` + `X-Comment-Sync-Secret` (same check as the event endpoint). Body is an exact-key object `{snapshotGeneration, baselineComplete, outboxCaughtUp, outboxLagSeconds, unexplainedDiffs}`; it is stored in `comment_readiness_metadata` with `last_reconciled_at` set to the server's own canonical UTC microsecond time. It returns `204` and never reports the numbers back. It deliberately does **not** infer completeness: the caller must pass what it measured, so the gate cannot self-certify.
- All other paths return 501 `not_implemented`.
- Cron `scheduled()` handler: runs the comment sender (`src/comment-sync.js`). Each pass claims a leased batch from Supabase (`public.comment_outbox_claim`), applies it through the same handler as `POST /internal/v1/comment-events`, then acks what D1 accepted or nacks the rest. It does nothing until all of `SUPABASE_RPC_URL`, `SUPABASE_SYNC_TOKEN`, `SYNC_SECRET` and the `DB` binding exist, so an unconfigured deploy is inert rather than harmful.

The internal consumer requires a D1 binding named `DB`. `edge/migrations/0001_comment_shadow.sql` creates the processed-event, comment-shadow, and empty-by-default readiness metadata tables. Source IDs and versions are TEXT with 128-digit zero-padded numeric sort keys; `aggregateVersion` remains a decimal string end-to-end and is bound to `source_version` without JS number conversion. Comment timestamps must be canonical UTC `YYYY-MM-DDTHH:mm:ss.ffffffZ`; the six fractional digits are preserved verbatim in `created_at_order`. Event IDs are unique, events are applied in D1 batches, and newer aggregate versions supersede older versions. Deletes are tombstones; stale upserts cannot resurrect them. `processed_at` is intended to mark the event in the same D1 batch as the projection write, subject to real D1 transaction verification.

Events contain only the allowlisted comment projection payload fields; structured sensitive keys and unknown keys are rejected before writing. Free-text fields such as `body`, `author`, `deviceModel`, and `systemName` are not scanned for credential-like substrings. The handler does not log or echo the secret or incoming payload. SHA-256 fingerprints detect `eventId` reuse with a different envelope. The route assumes an already-authenticated service caller; source authentication lives in the Supabase RPCs, not here.

The comment read endpoint fails closed until the reconciler posts verified readiness metadata after baseline, outbox catch-up, and reconciliation. Nothing self-certifies: absent or unsafe metadata means `503 not_ready`, and setting `COMMENTS_READ_READY` cannot open it. This route does not make the D1 projection complete by itself. Old App writes remain in Supabase, and group and personal chat remain on Supabase. App cache-first behaviour remains a separate client repository concern and is not implemented by this Worker.

## Sender contract (not deployed)

`src/comment-sync.js` is the piece that actually moves events; everything else here only defines the two ends. Its rules:

- **D1 first, ACK second.** The ACK only happens after the whole chunk came back `applied + duplicates == chunk size`. A crash between the D1 commit and the ACK replays the batch, and D1 dedupes on `eventId` + payload hash.
- **Never a silent success.** A partial or failed chunk is nacked with a short error code, gets an exponential `available_at` backoff, and its lease expires so another pass can retry it.
- **Bounded chunks.** 100 events or ~450 KB, whichever comes first; an individual event too large for the endpoint is nacked with `event_too_large` so it cannot block the queue behind it.
- **No credentials in output.** The sender returns counters only. The sync token is sent as `x-comment-sync-token` and read server-side by `private.comment_sync_authorized()`; the publishable app key is explicitly revoked from the claim/ack functions.
- **Not verified.** The sender has never run against a real Supabase project or a real D1 database. `src/comment-sync.test.js` stubs both the RPC and the apply step, so it proves the control flow only, not SQL, leases, or Cron behaviour.

## Verification

Everything runs in `.github/workflows/edge-d1-test.yml`, against a local Miniflare/SQLite D1 shim on the runner — no Cloudflare account, token, remote database or deploy is involved.

1. **Schema.** `migrations/0001` is applied twice to prove idempotency, then the object set, the empty-by-default readiness table, and the `STRICT`/`CHECK` rejections are asserted through real SQL.
2. **Unit tests.** `src/index.test.js` and `src/comment-sync.test.js` drive the handlers against a FakeD1 state machine. This proves request validation, idempotency intent and sender control flow, but not SQL, transactions or concurrency.
3. **Real HTTP integration.** `integration/comment-shadow.mjs` starts the Worker with `wrangler dev --local` and drives it over HTTP: missing/wrong secret (401), first write / replay / newer version / stale version / delete (202), `eventId` reuse with a changed payload (409), unknown kind (400), and the closed read route (503, `private, no-store`). The workflow then reads the table back to prove a late v1/v2 upsert cannot resurrect the v3 tombstone and that every accepted event is marked processed.

What is still unverified: the sender has never run against a real Supabase project, and the read route has never served a real row, because readiness has never been written.
