-- v1.0.0 solo dungeon progress and battle logs.
-- players.realm_order already has no upper-bound CHECK constraint.

CREATE TABLE solo_dungeon_progress (
    player_id       BIGINT      NOT NULL REFERENCES players(id) ON DELETE CASCADE,
    dungeon_code    VARCHAR(48) NOT NULL,
    first_cleared   BOOLEAN     NOT NULL DEFAULT FALSE,
    best_rounds     INT,
    total_clears    INT         NOT NULL DEFAULT 0 CHECK (total_clears >= 0),
    daily_attempts  INT         NOT NULL DEFAULT 0 CHECK (daily_attempts >= 0),
    daily_extra     INT         NOT NULL DEFAULT 0 CHECK (daily_extra >= 0),
    attempt_date    DATE        NOT NULL,
    updated_at      TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (player_id, dungeon_code)
);

CREATE TABLE solo_dungeon_logs (
    id              BIGSERIAL   PRIMARY KEY,
    player_id       BIGINT      NOT NULL REFERENCES players(id) ON DELETE CASCADE,
    dungeon_code    VARCHAR(48) NOT NULL,
    victory         BOOLEAN     NOT NULL,
    sweep           BOOLEAN     NOT NULL DEFAULT FALSE,
    waves_cleared   INT         NOT NULL CHECK (waves_cleared >= 0),
    rounds          INT         NOT NULL CHECK (rounds >= 0),
    reward_json     JSONB       NOT NULL DEFAULT '{}'::jsonb CHECK (jsonb_typeof(reward_json) = 'object'),
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_solo_dungeon_logs_player ON solo_dungeon_logs (player_id, created_at DESC);
