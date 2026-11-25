-- Participation in product measurement (US51, US52). Without a granted row no event leaves the API.
-- analytics_id is the pseudonymous key sent to the analytics provider; withdrawing clears it, and a
-- new consent issues a different one, so old and new events cannot be joined.
CREATE TABLE analytics_consents (
    student_id uuid PRIMARY KEY REFERENCES students(id) ON DELETE CASCADE,
    granted boolean NOT NULL,
    analytics_id uuid UNIQUE,
    version varchar(16) NOT NULL,
    updated_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT analytics_consents_id_when_granted CHECK (granted = (analytics_id IS NOT NULL))
);
