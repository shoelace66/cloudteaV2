CREATE TABLE customer_avatar (
    id uuid PRIMARY KEY,
    user_id uuid NOT NULL UNIQUE REFERENCES platform_user(id),
    image_bytes bytea NOT NULL CHECK (octet_length(image_bytes) BETWEEN 1 AND 2097152),
    media_type varchar(40) NOT NULL CHECK (media_type = 'image/jpeg'),
    sha256 char(64) NOT NULL,
    width integer NOT NULL CHECK (width BETWEEN 1 AND 512),
    height integer NOT NULL CHECK (height BETWEEN 1 AND 512),
    updated_at timestamptz NOT NULL DEFAULT now()
);
