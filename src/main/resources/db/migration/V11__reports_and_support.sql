-- A report asks the team to review a listing; it never changes the listing's availability automatically.
ALTER TABLE listings ADD COLUMN under_review boolean NOT NULL DEFAULT false;

CREATE TABLE reports (
 id uuid PRIMARY KEY,
 reporter_id uuid NOT NULL REFERENCES students ON DELETE CASCADE,
 listing_id uuid NOT NULL REFERENCES listings ON DELETE CASCADE,
 deal_id uuid REFERENCES deals ON DELETE CASCADE,
 reason varchar(30) NOT NULL CHECK (reason IN ('prohibited_item','misleading','suspected_fraud','offensive','other')),
 detail varchar(1000),
 status varchar(10) NOT NULL DEFAULT 'open' CHECK (status IN ('open','reviewing','closed')),
 created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
 -- Deal reports are reserved for a later increment.
 CHECK (deal_id IS NULL)
);
CREATE UNIQUE INDEX reports_one_open_per_student_listing ON reports(reporter_id,listing_id) WHERE status IN ('open','reviewing');
CREATE INDEX reports_queue ON reports(status,created_at,id);
CREATE INDEX reports_listing_open ON reports(listing_id) WHERE status IN ('open','reviewing');

CREATE TABLE support_tickets (
 id uuid PRIMARY KEY,
 student_id uuid NOT NULL REFERENCES students ON DELETE CASCADE,
 subject varchar(100) NOT NULL CHECK (length(btrim(subject)) > 0),
 body varchar(2000) NOT NULL CHECK (length(btrim(body)) > 0),
 status varchar(10) NOT NULL DEFAULT 'open' CHECK (status IN ('open','reviewing','closed')),
 created_at timestamptz NOT NULL DEFAULT clock_timestamp()
);
CREATE INDEX support_tickets_student ON support_tickets(student_id,created_at DESC,id DESC);
CREATE INDEX support_tickets_queue ON support_tickets(status,created_at,id);
