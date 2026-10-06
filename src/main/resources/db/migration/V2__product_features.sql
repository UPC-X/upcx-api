CREATE TABLE favorites (
 student_id uuid NOT NULL REFERENCES students,
 listing_id uuid NOT NULL REFERENCES listings,
 created_at timestamptz NOT NULL DEFAULT now(),
 PRIMARY KEY (student_id, listing_id)
);
CREATE INDEX favorites_student_created ON favorites(student_id, created_at DESC);
CREATE INDEX listings_seller_created ON listings(seller_id, created_at DESC);
CREATE INDEX conversations_buyer ON conversations(buyer_id);

ALTER TABLE conversations ADD COLUMN created_at timestamptz;
-- Older conversations have no recorded creation time; inherit the listing time.
UPDATE conversations c SET created_at=l.created_at FROM listings l WHERE l.id=c.listing_id;
ALTER TABLE conversations ALTER COLUMN created_at SET DEFAULT now();
ALTER TABLE conversations ALTER COLUMN created_at SET NOT NULL;
ALTER TABLE conversations ADD COLUMN last_activity_at timestamptz;
UPDATE conversations c SET last_activity_at=greatest(c.created_at,
 coalesce((SELECT max(m.created_at) FROM messages m WHERE m.conversation_id=c.id),c.created_at));
ALTER TABLE conversations ALTER COLUMN last_activity_at SET DEFAULT now();
ALTER TABLE conversations ALTER COLUMN last_activity_at SET NOT NULL;
CREATE INDEX conversations_activity ON conversations(last_activity_at DESC);

-- Legacy reviews have no original timestamp; new reviews record their creation.
ALTER TABLE reviews ADD COLUMN created_at timestamptz NOT NULL DEFAULT now();
