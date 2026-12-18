-- V8: Permanent Hall of the Fallen (英灵碑) & daily incense tributes
CREATE TABLE fallen_cultivators (
    id BIGSERIAL PRIMARY KEY,
    dao_name VARCHAR(32) NOT NULL,
    avatar_code VARCHAR(64) NOT NULL,
    spirit_root VARCHAR(16) NOT NULL,
    sect_name VARCHAR(32) NOT NULL DEFAULT '散修',
    sect_title VARCHAR(64) NOT NULL DEFAULT '无门无派',
    realm_code VARCHAR(32) NOT NULL,
    realm_name VARCHAR(32) NOT NULL,
    realm_order INT NOT NULL,
    exp BIGINT NOT NULL DEFAULT 0,
    cause_type VARCHAR(16) NOT NULL CHECK (cause_type IN ('BATTLE', 'TRIBULATION')),
    cause_name VARCHAR(64) NOT NULL,
    region_name VARCHAR(64) NOT NULL,
    tribute_count INT NOT NULL DEFAULT 0 CHECK (tribute_count >= 0),
    died_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_fallen_died_at ON fallen_cultivators (died_at DESC, id DESC);
CREATE INDEX idx_fallen_realm ON fallen_cultivators (realm_order DESC, exp DESC, id ASC);

CREATE TABLE fallen_tributes (
    fallen_id BIGINT NOT NULL REFERENCES fallen_cultivators(id) ON DELETE CASCADE,
    player_id BIGINT NOT NULL REFERENCES players(id) ON DELETE CASCADE,
    tribute_date DATE NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (fallen_id, player_id, tribute_date)
);

CREATE INDEX idx_fallen_tributes_player ON fallen_tributes (player_id);
