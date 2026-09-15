CREATE TABLE students (
 id uuid PRIMARY KEY, email varchar(254) UNIQUE NOT NULL,
 name varchar(80) NOT NULL, password_hash text NOT NULL,
 verified boolean NOT NULL DEFAULT false,
 CHECK (email ~ '^[^@[:space:]]+@upc\.edu\.pe$')
);
CREATE TABLE challenges (
 id uuid PRIMARY KEY, student_id uuid NOT NULL REFERENCES students,
 purpose varchar(10) NOT NULL CHECK (purpose IN ('verify','reset')),
 secret_hash text NOT NULL, expires_at timestamptz NOT NULL,
 attempts int NOT NULL DEFAULT 0, used boolean NOT NULL DEFAULT false,
 created_at timestamptz NOT NULL DEFAULT now()
);
CREATE TABLE sessions (
 token_hash text PRIMARY KEY, student_id uuid NOT NULL REFERENCES students,
 expires_at timestamptz NOT NULL
);
CREATE TABLE images (
 id uuid PRIMARY KEY, owner_id uuid NOT NULL REFERENCES students,
 content_type text NOT NULL, created_at timestamptz NOT NULL DEFAULT now()
);
CREATE TABLE listings (
 id uuid PRIMARY KEY, seller_id uuid NOT NULL REFERENCES students,
 title varchar(100) NOT NULL, description varchar(2000) NOT NULL,
 price numeric(10,2) NOT NULL CHECK (price > 0),
 campus varchar(30) NOT NULL CHECK (campus IN ('Monterrico','San Miguel','San Isidro','Villa')),
 category varchar(30) NOT NULL, condition varchar(20) NOT NULL,
 image_id uuid NOT NULL REFERENCES images,
 status varchar(12) NOT NULL DEFAULT 'available' CHECK (status IN ('available','reserved','sold','withdrawn')),
 created_at timestamptz NOT NULL DEFAULT now()
);
CREATE TABLE conversations (
 id uuid PRIMARY KEY, listing_id uuid NOT NULL REFERENCES listings,
 buyer_id uuid NOT NULL REFERENCES students,
 UNIQUE (listing_id, buyer_id)
);
CREATE TABLE messages (
 id uuid PRIMARY KEY, conversation_id uuid NOT NULL REFERENCES conversations,
 sender_id uuid NOT NULL REFERENCES students, content varchar(2000) NOT NULL,
 created_at timestamptz NOT NULL DEFAULT now()
);
CREATE TABLE deals (
 id uuid PRIMARY KEY, conversation_id uuid UNIQUE NOT NULL REFERENCES conversations,
 price numeric(10,2) NOT NULL CHECK (price > 0), campus varchar(30) NOT NULL,
 meeting_point varchar(200) NOT NULL, meeting_at timestamptz NOT NULL,
 buyer_accepted boolean NOT NULL DEFAULT false, seller_accepted boolean NOT NULL DEFAULT false,
 buyer_confirmed boolean NOT NULL DEFAULT false, seller_confirmed boolean NOT NULL DEFAULT false,
 status varchar(12) NOT NULL DEFAULT 'proposed' CHECK (status IN ('proposed','agreed','completed','cancelled')),
 CHECK (status <> 'completed' OR (buyer_confirmed AND seller_confirmed)),
 CHECK (status NOT IN ('agreed','completed') OR (buyer_accepted AND seller_accepted))
);
ALTER TABLE listings ADD COLUMN reserved_deal_id uuid REFERENCES deals;
CREATE TABLE reviews (
 id uuid PRIMARY KEY, deal_id uuid NOT NULL REFERENCES deals,
 reviewer_id uuid NOT NULL REFERENCES students, rating int NOT NULL CHECK (rating BETWEEN 1 AND 5),
 comment varchar(1000) NOT NULL, UNIQUE (deal_id, reviewer_id)
);
CREATE INDEX sessions_expiry ON sessions(expires_at);
CREATE INDEX challenges_student ON challenges(student_id, created_at DESC);
CREATE INDEX listings_created ON listings(created_at DESC);
CREATE INDEX messages_conversation ON messages(conversation_id, created_at);
