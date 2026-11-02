-- Proof of which terms each student accepted and when. A new version asks everyone again.
CREATE TABLE terms_acceptances (
 student_id uuid NOT NULL REFERENCES students ON DELETE CASCADE,
 version varchar(20) NOT NULL,
 accepted_at timestamptz NOT NULL DEFAULT now(),
 PRIMARY KEY (student_id, version)
);

-- What a sign-up accepted waits with its name and password until the mailbox is proven.
ALTER TABLE challenges ADD COLUMN pending_terms_version varchar(20);
