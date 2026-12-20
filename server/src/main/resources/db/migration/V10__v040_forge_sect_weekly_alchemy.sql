-- v0.4.0 forge, sect treasury/weeklies, and alchemist advancement.
ALTER TABLE sect_members ADD COLUMN lifetime_contribution BIGINT NOT NULL DEFAULT 0 CHECK (lifetime_contribution >= 0);
UPDATE sect_members SET lifetime_contribution = contribution;

CREATE TABLE sect_shop_purchases (
    sect_id BIGINT NOT NULL REFERENCES sects(id) ON DELETE CASCADE,
    player_id BIGINT NOT NULL REFERENCES players(id) ON DELETE CASCADE,
    week_key VARCHAR(12) NOT NULL,
    goods_code VARCHAR(48) NOT NULL,
    bought_count INT NOT NULL DEFAULT 0 CHECK (bought_count >= 0),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (player_id, week_key, goods_code)
);
CREATE INDEX idx_sect_shop_purchases_sect ON sect_shop_purchases(sect_id, week_key);

CREATE TABLE sect_weekly_bosses (
    id BIGSERIAL PRIMARY KEY,
    sect_id BIGINT NOT NULL REFERENCES sects(id) ON DELETE CASCADE,
    week_key VARCHAR(12) NOT NULL,
    boss_code VARCHAR(48) NOT NULL,
    boss_name VARCHAR(64) NOT NULL,
    max_hp BIGINT NOT NULL CHECK (max_hp > 0),
    current_hp BIGINT NOT NULL CHECK (current_hp BETWEEN 0 AND max_hp),
    defeated_at TIMESTAMPTZ,
    reward_distributed BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (sect_id, week_key)
);

CREATE TABLE sect_boss_attempts (
    id BIGSERIAL PRIMARY KEY,
    weekly_boss_id BIGINT NOT NULL REFERENCES sect_weekly_bosses(id) ON DELETE CASCADE,
    sect_id BIGINT NOT NULL REFERENCES sects(id) ON DELETE CASCADE,
    player_id BIGINT NOT NULL REFERENCES players(id) ON DELETE CASCADE,
    attempt_date DATE NOT NULL,
    damage BIGINT NOT NULL CHECK (damage >= 0),
    battle_log JSONB NOT NULL CHECK (jsonb_typeof(battle_log) = 'array'),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX idx_sect_boss_attempts_daily ON sect_boss_attempts(player_id, attempt_date);
CREATE INDEX idx_sect_boss_attempts_rank ON sect_boss_attempts(weekly_boss_id, player_id);

CREATE TABLE item_forge_logs (
    id BIGSERIAL PRIMARY KEY,
    player_id BIGINT NOT NULL REFERENCES players(id) ON DELETE CASCADE,
    player_item_id BIGINT NOT NULL,
    item_code VARCHAR(64) NOT NULL,
    action_type VARCHAR(16) NOT NULL CHECK (action_type IN ('ENHANCE', 'REFORGE_ROLL', 'REFORGE_APPLY')),
    success BOOLEAN NOT NULL,
    before_level INT NOT NULL DEFAULT 0 CHECK (before_level >= 0),
    after_level INT NOT NULL DEFAULT 0 CHECK (after_level >= 0),
    delta_stones BIGINT NOT NULL DEFAULT 0,
    detail_json JSONB NOT NULL CHECK (jsonb_typeof(detail_json) = 'object'),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX idx_item_forge_logs_player ON item_forge_logs(player_id, created_at DESC);

ALTER TABLE alchemy_exams ADD COLUMN IF NOT EXISTS target_rank VARCHAR(32) NOT NULL DEFAULT 'JUNIOR_ALCHEMIST';
ALTER TABLE players DROP CONSTRAINT IF EXISTS ck_players_alchemy_rank;
ALTER TABLE players ADD CONSTRAINT ck_players_alchemy_rank CHECK (alchemy_rank IN ('NONE', 'JUNIOR_ALCHEMIST', 'INTERMEDIATE_ALCHEMIST', 'SENIOR_ALCHEMIST'));
