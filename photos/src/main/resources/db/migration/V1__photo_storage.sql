CREATE TABLE photo_batch (
    id uuid PRIMARY KEY,
    fingerprint bytea NOT NULL,
    touched_at timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX photo_batch_age_idx ON photo_batch(touched_at);

CREATE TABLE stored_photo (
    id uuid PRIMARY KEY,
    batch_id uuid NOT NULL REFERENCES photo_batch(id) ON DELETE CASCADE,
    position integer NOT NULL,
    mime_type varchar(16) NOT NULL CHECK (mime_type IN ('image/jpeg', 'image/png')),
    content bytea NOT NULL,
    thumbnail bytea NOT NULL,
    UNIQUE (batch_id, position)
);
