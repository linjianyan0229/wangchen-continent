-- V11: v0.7.0 锁妖塔、异步切磋战报、宗门讲道与历练增益
CREATE TABLE tower_progress (
    player_id BIGINT PRIMARY KEY REFERENCES players(id) ON DELETE CASCADE,
    best_floor INT NOT NULL DEFAULT 0 CHECK (best_floor BETWEEN 0 AND 100),
    weekly_floor INT NOT NULL DEFAULT 0 CHECK (weekly_floor BETWEEN 0 AND 100),
    week_key VARCHAR(12) NOT NULL DEFAULT '',
    daily_attempts INT NOT NULL DEFAULT 0 CHECK (daily_attempts >= 0),
    attempt_date DATE,
    best_reached_at TIMESTAMPTZ,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX idx_tower_progress_rank ON tower_progress(best_floor DESC, best_reached_at ASC, player_id ASC);
CREATE INDEX idx_tower_progress_week ON tower_progress(week_key, weekly_floor DESC, player_id ASC);

CREATE TABLE tower_challenge_logs (
    id BIGSERIAL PRIMARY KEY,
    player_id BIGINT NOT NULL REFERENCES players(id) ON DELETE CASCADE,
    floor INT NOT NULL CHECK (floor BETWEEN 1 AND 100),
    week_key VARCHAR(12) NOT NULL,
    victory BOOLEAN NOT NULL,
    rounds INT NOT NULL CHECK (rounds BETWEEN 1 AND 30),
    reward_json JSONB NOT NULL DEFAULT '{}'::jsonb CHECK (jsonb_typeof(reward_json) = 'object'),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX idx_tower_logs_player ON tower_challenge_logs(player_id, created_at DESC);

CREATE TABLE duel_logs (
    id BIGSERIAL PRIMARY KEY,
    challenger_id BIGINT NOT NULL REFERENCES players(id) ON DELETE CASCADE,
    defender_id BIGINT NOT NULL REFERENCES players(id) ON DELETE CASCADE,
    challenger_name VARCHAR(24) NOT NULL,
    defender_name VARCHAR(24) NOT NULL,
    winner_id BIGINT,
    rounds INT NOT NULL CHECK (rounds BETWEEN 1 AND 30),
    battle_log JSONB NOT NULL DEFAULT '[]'::jsonb CHECK (jsonb_typeof(battle_log) = 'array'),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CHECK (challenger_id <> defender_id)
);
CREATE INDEX idx_duel_logs_challenger ON duel_logs(challenger_id, created_at DESC);
CREATE INDEX idx_duel_logs_defender ON duel_logs(defender_id, created_at DESC);

CREATE TABLE sect_daily_sermons (
    player_id BIGINT NOT NULL REFERENCES players(id) ON DELETE CASCADE,
    sect_id BIGINT NOT NULL REFERENCES sects(id) ON DELETE CASCADE,
    sermon_date DATE NOT NULL,
    exp_gained BIGINT NOT NULL CHECK (exp_gained >= 0),
    contribution_gained INT NOT NULL DEFAULT 0 CHECK (contribution_gained >= 0),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (player_id, sermon_date)
);

ALTER TABLE players ADD COLUMN IF NOT EXISTS exp_buff_until TIMESTAMPTZ;
ALTER TABLE players ADD COLUMN IF NOT EXISTS exp_buff_started_at TIMESTAMPTZ;
ALTER TABLE players ADD COLUMN IF NOT EXISTS exp_buff_ratio NUMERIC(4,2) NOT NULL DEFAULT 0 CHECK (exp_buff_ratio BETWEEN 0 AND 2);
