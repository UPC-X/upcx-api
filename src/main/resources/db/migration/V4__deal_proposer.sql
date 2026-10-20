-- Preserve authorship when either participant later revises the encounter.
ALTER TABLE deals ADD COLUMN proposer_id uuid REFERENCES students;
-- Older rows only identify the proposer while exactly one participant accepted.
-- Leave ambiguous authorship unknown rather than assigning it to an arbitrary participant.
UPDATE deals d SET proposer_id=CASE WHEN d.buyer_accepted THEN c.buyer_id ELSE l.seller_id END
FROM conversations c JOIN listings l ON l.id=c.listing_id
WHERE c.id=d.conversation_id AND d.buyer_accepted <> d.seller_accepted;
