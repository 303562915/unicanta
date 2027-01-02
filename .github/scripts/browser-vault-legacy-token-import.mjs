// One-off migration: store legacy Supabase identity tokens encrypted with the Worker secret,
// so /api/v1/browser-vault/rekey can re-encrypt old browser vault payloads to the current token.
import crypto from "node:crypto";

const {
  SUPABASE_ACCESS_TOKEN,
  SUPABASE_PROJECT_REF = "axuhfogeovtsbxokqccf",
  CLOUDFLARE_D1_TOKEN,
  CLOUDFLARE_ACCOUNT_ID = "b26f72da84a182f2702ae1e1b175c467",
  CLOUDFLARE_D1_DATABASE_ID = "3fd49186-eaa0-4316-8cc8-a2dbfc2cf71b",
  IDENTITY_HMAC_SECRET,
} = process.env;

for (const [name, value] of Object.entries({
  SUPABASE_ACCESS_TOKEN,
  CLOUDFLARE_D1_TOKEN,
  IDENTITY_HMAC_SECRET,
})) {
  if (!value) throw new Error(`${name} is required`);
}

const legacyKey = crypto
  .createHash("sha256")
  .update(`lv1:${IDENTITY_HMAC_SECRET}`, "utf8")
  .digest();

function encryptLegacyToken(token) {
  const iv = crypto.randomBytes(12);
  const cipher = crypto.createCipheriv("aes-256-gcm", legacyKey, iv);
  const ciphertext = Buffer.concat([cipher.update(token, "utf8"), cipher.final()]);
  const tag = cipher.getAuthTag();
  return Buffer.concat([iv, ciphertext, tag]).toString("base64");
}

async function supabaseQuery(sql) {
  const response = await fetch(
    `https://api.supabase.com/v1/projects/${SUPABASE_PROJECT_REF}/database/query`,
    {
      method: "POST",
      headers: {
        Authorization: `Bearer ${SUPABASE_ACCESS_TOKEN}`,
        "Content-Type": "application/json",
      },
      body: JSON.stringify({ query: sql }),
    },
  );
  if (!response.ok) throw new Error(`supabase query failed: ${response.status}`);
  return response.json();
}

async function d1Query(sql, params) {
  const response = await fetch(
    `https://api.cloudflare.com/client/v4/accounts/${CLOUDFLARE_ACCOUNT_ID}/d1/database/${CLOUDFLARE_D1_DATABASE_ID}/query`,
    {
      method: "POST",
      headers: {
        Authorization: `Bearer ${CLOUDFLARE_D1_TOKEN}`,
        "Content-Type": "application/json",
      },
      body: JSON.stringify({ sql, params }),
    },
  );
  const body = await response.json().catch(() => ({}));
  if (!response.ok || body.success !== true) {
    throw new Error(`d1 query failed: ${response.status}`);
  }
}

const rows = await supabaseQuery(
  "select v.user_id, u.token from public.browser_vault v join public.canta_users u on u.id::text = v.user_id where v.user_id not like 'tok:%'",
);
if (!Array.isArray(rows)) throw new Error("unexpected Supabase response");

for (const row of rows) {
  if (!row?.user_id || !row?.token) continue;
  const ciphertext = encryptLegacyToken(String(row.token));
  await d1Query(
    `INSERT INTO browser_vault_legacy_token (user_id, token_ciphertext, updated_at)
     VALUES (?, ?, ?)
     ON CONFLICT(user_id) DO UPDATE SET token_ciphertext=excluded.token_ciphertext, updated_at=excluded.updated_at`,
    [String(row.user_id), ciphertext, new Date().toISOString()],
  );
}
console.log(`legacy vault tokens imported: ${rows.length}`);
