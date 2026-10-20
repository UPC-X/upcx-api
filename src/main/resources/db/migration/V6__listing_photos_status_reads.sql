-- Several photos per listing. Position 0 is the cover and is mirrored in listings.image_id.
CREATE TABLE listing_images (
 listing_id uuid NOT NULL REFERENCES listings ON DELETE CASCADE,
 image_id uuid NOT NULL REFERENCES images,
 position int NOT NULL CHECK (position BETWEEN 0 AND 4),
 PRIMARY KEY (listing_id, image_id),
 UNIQUE (listing_id, position)
);
INSERT INTO listing_images(listing_id,image_id,position) SELECT id,image_id,0 FROM listings;

-- Paused listings leave the catalog but keep their photos, favorites and conversations.
ALTER TABLE listings DROP CONSTRAINT listings_status_check;
ALTER TABLE listings ADD CONSTRAINT listings_status_check CHECK (status IN ('available','paused','reserved','sold','withdrawn'));

-- One read marker per participant; unread counts compare message times against it.
CREATE TABLE conversation_reads (
 conversation_id uuid NOT NULL REFERENCES conversations ON DELETE CASCADE,
 student_id uuid NOT NULL REFERENCES students,
 read_at timestamptz NOT NULL DEFAULT now(),
 PRIMARY KEY (conversation_id, student_id)
);
