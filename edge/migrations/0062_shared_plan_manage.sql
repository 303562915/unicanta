-- Per-list visibility and optional cover without rewriting historical shared-plan rows.
CREATE TABLE IF NOT EXISTS shared_plan_settings (
  plan_id TEXT PRIMARY KEY NOT NULL
    CHECK (length(plan_id) BETWEEN 1 AND 20 AND plan_id NOT GLOB '*[^0-9]*' AND substr(plan_id, 1, 1) <> '0'),
  visibility TEXT NOT NULL DEFAULT 'public' CHECK (visibility IN ('public', 'private')),
  cover_image TEXT NOT NULL DEFAULT '' CHECK (length(cover_image) <= 300000)
) STRICT;
