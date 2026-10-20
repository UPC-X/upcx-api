-- A sign-up's name and password wait on its own challenge. Only the client holding that challenge,
-- with the code sent to the mailbox, can apply them; any other proof of the mailbox discards them.
ALTER TABLE challenges ADD COLUMN pending_name varchar(80), ADD COLUMN pending_password_hash text;

-- Sign-ups still in flight keep working: their open codes carry what was typed at registration.
UPDATE challenges c SET pending_name = s.name, pending_password_hash = s.password_hash
FROM students s
WHERE c.student_id = s.id AND NOT s.verified AND s.password_hash IS NOT NULL
  AND c.purpose = 'verify' AND NOT c.used;
UPDATE students SET password_hash = NULL WHERE NOT verified;
