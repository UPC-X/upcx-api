-- A chat message may carry one private voice note recorded in the app, instead of words or a photo.
CREATE TABLE voice_notes (
 id uuid PRIMARY KEY, owner_id uuid NOT NULL REFERENCES students,
 content_type text NOT NULL CHECK (content_type IN ('audio/mp4','audio/webm','audio/ogg')),
 duration_ms integer NOT NULL CHECK (duration_ms BETWEEN 500 AND 120000),
 byte_size integer NOT NULL CHECK (byte_size > 0),
 created_at timestamptz NOT NULL DEFAULT now()
);
ALTER TABLE messages ADD COLUMN voice_note_id uuid REFERENCES voice_notes;
CREATE UNIQUE INDEX messages_voice_note ON messages(voice_note_id) WHERE voice_note_id IS NOT NULL;
ALTER TABLE messages DROP CONSTRAINT messages_has_body;
ALTER TABLE messages ADD CONSTRAINT messages_has_body CHECK (image_id IS NOT NULL OR voice_note_id IS NOT NULL OR length(btrim(content)) > 0);
-- A message carries a photo or a voice note, never both.
ALTER TABLE messages ADD CONSTRAINT messages_one_attachment CHECK (image_id IS NULL OR voice_note_id IS NULL);
