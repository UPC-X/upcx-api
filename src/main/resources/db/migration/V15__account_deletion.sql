-- A closed account keeps its row, without anything that identifies its owner, so closed deals, messages and reviews
-- stay whole for the other person. The freed address can register a new account.
ALTER TABLE students ADD COLUMN deleted_at timestamptz;

ALTER TABLE challenges DROP CONSTRAINT challenges_purpose_check;
ALTER TABLE challenges ADD CONSTRAINT challenges_purpose_check CHECK (purpose IN ('verify','reset','login','delete'));
