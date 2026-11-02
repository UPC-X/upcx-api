-- A block stops new contact in both directions. Conversations and closed deals stay readable to both people.
CREATE TABLE student_blocks (
 blocker_id uuid NOT NULL REFERENCES students ON DELETE CASCADE,
 blocked_id uuid NOT NULL REFERENCES students ON DELETE CASCADE,
 created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
 PRIMARY KEY (blocker_id,blocked_id),
 CHECK (blocker_id <> blocked_id)
);
CREATE INDEX student_blocks_blocked ON student_blocks(blocked_id);

-- A report asks the team to review someone's conduct; it applies no sanction by itself.
CREATE TABLE student_reports (
 id uuid PRIMARY KEY,
 reporter_id uuid NOT NULL REFERENCES students ON DELETE CASCADE,
 reported_id uuid NOT NULL REFERENCES students ON DELETE CASCADE,
 conversation_id uuid REFERENCES conversations ON DELETE SET NULL,
 message_id uuid REFERENCES messages ON DELETE SET NULL,
 reason varchar(30) NOT NULL CHECK (reason IN ('harassment','threats','fraud','spam','inappropriate','other')),
 detail varchar(1000),
 status varchar(10) NOT NULL DEFAULT 'open' CHECK (status IN ('open','reviewing','closed')),
 created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
 CHECK (reporter_id <> reported_id)
);
CREATE UNIQUE INDEX student_reports_one_open ON student_reports(reporter_id,reported_id) WHERE status IN ('open','reviewing');
CREATE INDEX student_reports_queue ON student_reports(status,created_at,id);
