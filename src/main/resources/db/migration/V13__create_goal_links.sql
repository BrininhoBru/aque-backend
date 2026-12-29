-- #65: which goal each asset belongs to. No FK to assets on purpose: the sync deletes and
-- recreates the PLUGGY rows. No row = PENDING, row with goal = LINKED, null goal = DISMISSED.
CREATE TABLE goal_links (
    asset_key VARCHAR(100) PRIMARY KEY,
    goal_id   UUID         REFERENCES goals(id) ON DELETE CASCADE
);

-- assets that already exist must not show up as new: dismiss them all. The key mirrors
-- Asset.linkKey(). PLUGGY rows without external_id yet will show up as PENDING.
INSERT INTO goal_links (asset_key)
SELECT DISTINCT CASE WHEN source = 'MANUAL' THEN id::text ELSE external_id END
FROM assets
WHERE source = 'MANUAL' OR external_id IS NOT NULL;
