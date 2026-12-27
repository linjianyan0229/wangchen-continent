-- Platform identities live exactly as long as their game accounts.
ALTER TABLE users
    ADD COLUMN linyan_game_id VARCHAR(128),
    ADD COLUMN linyan_open_id VARCHAR(255),
    ADD CONSTRAINT ck_linyan_identity CHECK ((linyan_game_id IS NULL) = (linyan_open_id IS NULL)),
    ADD CONSTRAINT uq_linyan_identity UNIQUE (linyan_game_id, linyan_open_id);

-- Shared across restarts and workers. Never persist a usable launch credential.
CREATE TABLE linyan_once (
    game_id VARCHAR(128) NOT NULL,
    purpose VARCHAR(12) NOT NULL CHECK (purpose IN ('nonce', 'launch', 'ticket')),
    digest CHAR(64) NOT NULL,
    user_id BIGINT REFERENCES users(id) ON DELETE CASCADE,
    expires_at TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (game_id, purpose, digest),
    CHECK ((purpose = 'launch') = (user_id IS NOT NULL))
);
CREATE INDEX idx_linyan_once_expiry ON linyan_once (expires_at);
CREATE INDEX idx_linyan_once_user ON linyan_once (user_id) WHERE user_id IS NOT NULL;
