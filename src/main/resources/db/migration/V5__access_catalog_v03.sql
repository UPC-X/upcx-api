-- Accounts created from an email code have no password until the owner sets one.
ALTER TABLE students ALTER COLUMN password_hash DROP NOT NULL;
ALTER TABLE students ADD COLUMN campus varchar(30) CHECK (campus IN ('Monterrico','San Miguel','San Isidro','Villa'));
ALTER TABLE students ADD COLUMN career varchar(80);
ALTER TABLE students ADD COLUMN cycle varchar(20);
ALTER TABLE students ADD COLUMN language varchar(5) NOT NULL DEFAULT 'es' CHECK (language IN ('es','en'));
ALTER TABLE students ADD COLUMN payment_phone varchar(20);

ALTER TABLE challenges DROP CONSTRAINT challenges_purpose_check;
ALTER TABLE challenges ADD CONSTRAINT challenges_purpose_check CHECK (purpose IN ('verify','reset','login'));

-- Services and tutoring have no condition; products may also be marked "Como nuevo".
ALTER TABLE listings ADD COLUMN type varchar(10) NOT NULL DEFAULT 'product' CHECK (type IN ('product','service','tutoring'));
ALTER TABLE listings ADD COLUMN continuous boolean NOT NULL DEFAULT false;
ALTER TABLE listings ALTER COLUMN condition DROP NOT NULL;
ALTER TABLE listings ADD CONSTRAINT listings_condition_check CHECK (condition IS NULL OR condition IN ('Nuevo','Como nuevo','Usado'));
ALTER TABLE listings ADD CONSTRAINT listings_type_condition_check CHECK (type = 'product' OR condition IS NULL);
-- Free listings are allowed; the client warns about S/ 0 before publishing.
ALTER TABLE listings DROP CONSTRAINT listings_price_check;
ALTER TABLE listings ADD CONSTRAINT listings_price_check CHECK (price >= 0);
