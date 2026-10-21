-- What the payer declares about the transfer and what the receiver answers. Neither certifies a payment.
-- Older receipts declared nothing and wait as sent.
ALTER TABLE payment_evidences
 ADD COLUMN method varchar(5) CHECK (method IN ('yape','plin','other')),
 ADD COLUMN amount numeric(10,2) CHECK (amount > 0),
 ADD COLUMN reference varchar(4) CHECK (reference ~ '^[A-Za-z0-9]{1,4}$'),
 ADD COLUMN status varchar(8) NOT NULL DEFAULT 'sent' CHECK (status IN ('sent','received','disputed')),
 ADD COLUMN reviewed_by uuid REFERENCES students,
 ADD COLUMN reviewed_at timestamptz,
 ADD COLUMN note varchar(300),
 ADD COLUMN replaces_id uuid UNIQUE,
 -- An answer records who gave it and when, always both; a receipt still waiting has neither.
 ADD CONSTRAINT payment_evidences_review_check CHECK (num_nulls(reviewed_by, reviewed_at) = CASE WHEN status = 'sent' THEN 2 ELSE 0 END),
 ADD CONSTRAINT payment_evidences_reviewer_check CHECK (reviewed_by <> author_id),
 ADD CONSTRAINT payment_evidences_note_check CHECK (note IS NULL OR status = 'disputed');

-- A correction is a new receipt of the same deal and author; the corrected one stays as it was, and is corrected only once.
ALTER TABLE payment_evidences ADD CONSTRAINT payment_evidences_author_unique UNIQUE (id, deal_id, author_id);
ALTER TABLE payment_evidences ADD CONSTRAINT payment_evidences_replaces_fkey
 FOREIGN KEY (replaces_id, deal_id, author_id) REFERENCES payment_evidences(id, deal_id, author_id);
