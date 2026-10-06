ALTER TABLE images ADD COLUMN object_key text;
UPDATE images SET object_key = id::text || '.png';
ALTER TABLE images ALTER COLUMN object_key SET NOT NULL;
ALTER TABLE images ADD COLUMN purpose varchar(20) NOT NULL DEFAULT 'listing'
 CHECK (purpose IN ('listing','payment_evidence'));
ALTER TABLE images ADD CONSTRAINT images_object_key_unique UNIQUE (object_key);
ALTER TABLE images ADD CONSTRAINT images_owner_purpose_unique UNIQUE (id,owner_id,purpose);
ALTER TABLE deals ADD CONSTRAINT deals_conversation_unique UNIQUE (id,conversation_id);

CREATE TABLE payment_evidences (
 id uuid PRIMARY KEY,
 conversation_id uuid NOT NULL REFERENCES conversations,
 deal_id uuid NOT NULL,
 author_id uuid NOT NULL REFERENCES students,
 image_id uuid NOT NULL UNIQUE,
 image_purpose varchar(20) NOT NULL DEFAULT 'payment_evidence' CHECK (image_purpose = 'payment_evidence'),
 created_at timestamptz NOT NULL DEFAULT now(),
 FOREIGN KEY (deal_id,conversation_id) REFERENCES deals(id,conversation_id),
 FOREIGN KEY (image_id,author_id,image_purpose) REFERENCES images(id,owner_id,purpose)
);
CREATE INDEX payment_evidences_conversation ON payment_evidences(conversation_id,created_at);
