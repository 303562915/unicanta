// Pages Functions bypass the Worker router. Both entry points must honor the
// same comma/space-separated list of disabled write domains.
export function disabledWriteResponse(env, domain) {
  const raw = env?.EDGE_WRITE_KILL;
  if (typeof raw !== "string" || !raw) return null;
  const disabled = raw.toLowerCase().split(/[\s,]+/);
  if (!disabled.includes("all") && !disabled.includes(domain)) return null;
  return Response.json({ error: "write_disabled", domain }, {
    status: 503,
    headers: {
      "Cache-Control": "no-store",
      "Content-Type": "application/json; charset=utf-8",
      "X-Content-Type-Options": "nosniff",
    },
  });
}
