-- A chat message may carry one private photo and may answer an earlier message of its conversation.
ALTER TABLE images DROP CONSTRAINT images_purpose_check;
ALTER TABLE images ADD CONSTRAINT images_purpose_check CHECK (purpose IN ('listing','payment_evidence','chat_photo'));

ALTER TABLE messages ADD CONSTRAINT messages_conversation_unique UNIQUE (id,conversation_id);
ALTER TABLE messages ADD COLUMN image_id uuid REFERENCES images;
ALTER TABLE messages ADD COLUMN reply_to_id uuid;
-- The answered message belongs to the same conversation, so a reply never quotes someone else's thread.
ALTER TABLE messages ADD CONSTRAINT messages_reply_same_conversation
 FOREIGN KEY (reply_to_id,conversation_id) REFERENCES messages(id,conversation_id);
-- A photo may go without words; a message without a photo still needs them.
ALTER TABLE messages ADD CONSTRAINT messages_has_body CHECK (image_id IS NOT NULL OR length(btrim(content)) > 0);
CREATE UNIQUE INDEX messages_image ON messages(image_id) WHERE image_id IS NOT NULL;
