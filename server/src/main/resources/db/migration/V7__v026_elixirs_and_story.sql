-- V7: permanent elixir attribution and optional flags are persisted on players.flags.
CREATE TABLE player_elixir_usage (
    player_id BIGINT NOT NULL REFERENCES players(id) ON DELETE CASCADE,
    item_code VARCHAR(64) NOT NULL,
    used_count INT NOT NULL DEFAULT 0 CHECK (used_count >= 0),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (player_id, item_code)
);
