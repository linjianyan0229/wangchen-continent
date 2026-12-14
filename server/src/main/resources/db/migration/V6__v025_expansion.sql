-- V6: v0.2.5 realm expansion and durable tribulation audit.
-- The player session itself lives in players.flags so reconnects can resume it.
CREATE TABLE tribulation_logs (
    id                BIGSERIAL PRIMARY KEY,
    player_id         BIGINT NOT NULL,
    from_realm_code   VARCHAR(32) NOT NULL,
    to_realm_code     VARCHAR(32) NOT NULL,
    outcome           VARCHAR(32) NOT NULL,
    waves_survived    INT NOT NULL DEFAULT 0 CHECK (waves_survived >= 0),
    total_waves       INT NOT NULL CHECK (total_waves > 0),
    created_at        TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX idx_tribulation_logs_player_time
    ON tribulation_logs(player_id, created_at DESC);
