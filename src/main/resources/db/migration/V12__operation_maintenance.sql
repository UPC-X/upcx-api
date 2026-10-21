-- A system expiry has no student actor.
ALTER TABLE deal_events ALTER COLUMN actor_id DROP NOT NULL;
ALTER TABLE deal_events DROP CONSTRAINT deal_events_type_check;
ALTER TABLE deal_events ADD CONSTRAINT deal_events_type_check CHECK (type IN (
 'proposed','revised','accepted','confirmed','cancelled','no_show_reported','expired'));

ALTER TABLE notifications DROP CONSTRAINT notifications_kind_check;
ALTER TABLE notifications ADD CONSTRAINT notifications_kind_check CHECK (kind IN (
 'deal_proposed','deal_revised','deal_agreed','deal_cancelled','deal_no_show',
 'payment_evidence_sent','payment_evidence_received','payment_evidence_disputed',
 'deal_completed','review_received','deal_expired'));
