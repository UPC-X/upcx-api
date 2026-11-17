-- Students may close a deal on the price alone and settle where and when in their chat. Without a meeting time the
-- deal expires counting from the moment both accepted it, so that moment is kept.
ALTER TABLE deals ALTER COLUMN meeting_point DROP NOT NULL;
ALTER TABLE deals ALTER COLUMN meeting_at DROP NOT NULL;
ALTER TABLE deals ADD COLUMN agreed_at timestamptz;
UPDATE deals d SET agreed_at = (SELECT max(e.created_at) FROM deal_events e WHERE e.deal_id = d.id AND e.type = 'accepted')
 WHERE d.status IN ('agreed','completed','no_show');
