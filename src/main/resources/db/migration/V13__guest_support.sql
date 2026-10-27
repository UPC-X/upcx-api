-- An email address alone never links a guest request to an account.
ALTER TABLE support_tickets ALTER COLUMN student_id DROP NOT NULL;
ALTER TABLE support_tickets ADD COLUMN contact_email varchar(254);
ALTER TABLE support_tickets ADD CONSTRAINT support_ticket_contact CHECK (
 (student_id IS NOT NULL AND contact_email IS NULL) OR
 (student_id IS NULL AND contact_email IS NOT NULL AND length(btrim(contact_email)) > 0)
);
