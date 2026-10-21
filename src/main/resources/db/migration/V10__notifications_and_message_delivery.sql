-- A client-generated id makes a retried message the same delivery, not a second message.
ALTER TABLE messages ADD COLUMN client_id uuid;
ALTER TABLE messages ALTER COLUMN created_at SET DEFAULT clock_timestamp();
CREATE UNIQUE INDEX messages_client_delivery ON messages(conversation_id,sender_id,client_id) WHERE client_id IS NOT NULL;
CREATE INDEX messages_cursor ON messages(conversation_id,created_at,id);

CREATE TABLE notifications (
 id uuid PRIMARY KEY,
 recipient_id uuid NOT NULL REFERENCES students ON DELETE CASCADE,
 kind varchar(40) NOT NULL CHECK (kind IN ('deal_proposed','deal_revised','deal_agreed','deal_cancelled','deal_no_show',
  'payment_evidence_sent','payment_evidence_received','payment_evidence_disputed','deal_completed','review_received')),
 deal_id uuid NOT NULL REFERENCES deals ON DELETE CASCADE,
 conversation_id uuid NOT NULL REFERENCES conversations ON DELETE CASCADE,
 actor_id uuid REFERENCES students ON DELETE SET NULL,
 read_at timestamptz,
 created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
 CHECK (actor_id IS NULL OR actor_id <> recipient_id)
);
CREATE INDEX notifications_recipient ON notifications(recipient_id,created_at DESC,id DESC);
CREATE INDEX notifications_unread ON notifications(recipient_id) WHERE read_at IS NULL;
