-- Social OAuth2 (Google, Naver, Kakao) support on users

ALTER TABLE users
    ALTER COLUMN password_hash DROP NOT NULL,
    ADD COLUMN provider VARCHAR(20) NOT NULL DEFAULT 'LOCAL',
    ADD COLUMN provider_id VARCHAR(120),
    ADD COLUMN avatar_url VARCHAR(500);

CREATE UNIQUE INDEX idx_users_provider_id
    ON users(provider, provider_id)
    WHERE provider_id IS NOT NULL;
