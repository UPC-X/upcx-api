-- A conversation keeps every coordination: at most one open, the closed ones as its history.
-- revision counts the terms a deal had, so a participant accepts only the terms their screen shows.
ALTER TABLE deals ADD COLUMN created_at timestamptz, ADD COLUMN updated_at timestamptz,
 ADD COLUMN revision int NOT NULL DEFAULT 1 CHECK (revision >= 1);
-- Older deals recorded no times; each was the only deal of its conversation, so it takes the conversation's.
UPDATE deals d SET created_at = c.created_at, updated_at = c.last_activity_at FROM conversations c WHERE c.id = d.conversation_id;
-- clock_timestamp: every step waits for the listing lock first, so the transaction start could misorder deals and steps.
ALTER TABLE deals ALTER COLUMN created_at SET DEFAULT clock_timestamp(), ALTER COLUMN created_at SET NOT NULL,
 ALTER COLUMN updated_at SET DEFAULT clock_timestamp(), ALTER COLUMN updated_at SET NOT NULL;
ALTER TABLE deals DROP CONSTRAINT deals_conversation_id_key;
CREATE UNIQUE INDEX deals_one_active ON deals(conversation_id) WHERE status IN ('proposed','agreed');
CREATE INDEX deals_conversation_created ON deals(conversation_id, created_at DESC, id DESC);

-- A participant who waited in vain reports a no-show, which closes the deal like a cancellation.
ALTER TABLE deals DROP CONSTRAINT deals_status_check;
ALTER TABLE deals ADD CONSTRAINT deals_status_check CHECK (status IN ('proposed','agreed','completed','cancelled','no_show'));
-- Free listings can be coordinated too.
ALTER TABLE deals DROP CONSTRAINT deals_price_check;
ALTER TABLE deals ADD CONSTRAINT deals_price_check CHECK (price >= 0);

-- What each participant did to a deal, in order. Older deals start their record here.
CREATE TABLE deal_events (
 id uuid PRIMARY KEY,
 deal_id uuid NOT NULL REFERENCES deals,
 actor_id uuid NOT NULL REFERENCES students,
 type varchar(20) NOT NULL CHECK (type IN ('proposed','revised','accepted','confirmed','cancelled','no_show_reported')),
 reason varchar(300),
 created_at timestamptz NOT NULL DEFAULT clock_timestamp()
);
CREATE INDEX deal_events_history ON deal_events(deal_id, created_at, id);

-- A review may be just the stars.
ALTER TABLE reviews ALTER COLUMN comment DROP NOT NULL;

-- Deals never reserve or sell a continuous offer. Listings marked continuous that a deal already reserved or that
-- were sold keep behaving as single items, so their deals finish as they were agreed.
UPDATE listings SET continuous = false WHERE continuous AND (status IN ('reserved','sold') OR reserved_deal_id IS NOT NULL);
ALTER TABLE listings ADD CONSTRAINT listings_continuous_check
 CHECK (NOT continuous OR (reserved_deal_id IS NULL AND status NOT IN ('reserved','sold')));
