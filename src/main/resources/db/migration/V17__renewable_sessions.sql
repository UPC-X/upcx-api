-- The mobile app keeps its session open while it is used; the web keeps its fixed twelve hours.
ALTER TABLE sessions ADD COLUMN renewable boolean NOT NULL DEFAULT false;
