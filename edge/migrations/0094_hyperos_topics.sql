-- Non-usage-count HyperOS announcement preferences, stored with each email subscription.
ALTER TABLE hyperos_subscriptions ADD COLUMN weekly_progress INTEGER NOT NULL DEFAULT 1 CHECK (weekly_progress IN (0,1));
ALTER TABLE hyperos_subscriptions ADD COLUMN rom_announcements INTEGER NOT NULL DEFAULT 1 CHECK (rom_announcements IN (0,1));
ALTER TABLE hyperos_subscriptions ADD COLUMN hyperos_guides INTEGER NOT NULL DEFAULT 1 CHECK (hyperos_guides IN (0,1));
