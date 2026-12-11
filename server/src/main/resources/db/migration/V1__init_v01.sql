-- Wangchen v0.1: seven-table baseline for PostgreSQL 16 / Flyway.

-- 1. 账号表
CREATE TABLE users (
    id            BIGSERIAL PRIMARY KEY,
    username      VARCHAR(32)  NOT NULL UNIQUE,
    password_hash VARCHAR(128) NOT NULL,
    role          VARCHAR(16)  NOT NULL DEFAULT 'PLAYER', -- PLAYER | GM
    status        SMALLINT     NOT NULL DEFAULT 1,
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

-- 2. 角色主档
CREATE TABLE players (
    id                 BIGSERIAL PRIMARY KEY,
    user_id            BIGINT       NOT NULL UNIQUE REFERENCES users(id),
    dao_name           VARCHAR(24)  NOT NULL UNIQUE,
    avatar_code        VARCHAR(32)  NOT NULL DEFAULT 'actor_cultivator_cyan',
    spirit_root        VARCHAR(32)  NOT NULL,
    realm_code         VARCHAR(32)  NOT NULL,
    realm_order        INT          NOT NULL DEFAULT 1,
    exp                BIGINT       NOT NULL DEFAULT 0 CHECK (exp >= 0),
    spirit_stones      BIGINT       NOT NULL DEFAULT 0 CHECK (spirit_stones >= 0),
    stamina            INT          NOT NULL DEFAULT 100 CHECK (stamina >= 0),
    max_stamina        INT          NOT NULL DEFAULT 100,
    stamina_updated_at TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    hp                 INT          NOT NULL,
    max_hp             INT          NOT NULL,
    mp                 INT          NOT NULL,
    max_mp             INT          NOT NULL,
    atk                INT          NOT NULL,
    def                INT          NOT NULL,
    spd                INT          NOT NULL,
    idle_region_code   VARCHAR(64)  NOT NULL,
    idle_settled_at    TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    flags              JSONB        NOT NULL DEFAULT '{}'::jsonb,
    version            INT          NOT NULL DEFAULT 0,
    last_online_at     TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    created_at         TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

-- 3. 背包与已装备统一表
CREATE TABLE player_items (
    id          BIGSERIAL PRIMARY KEY,
    player_id   BIGINT      NOT NULL REFERENCES players(id),
    item_code   VARCHAR(64) NOT NULL,
    category    VARCHAR(24) NOT NULL, -- ELIXIR | EQUIP | MATERIAL | TOKEN
    quantity    INT         NOT NULL DEFAULT 1 CHECK (quantity > 0),
    equip_slot  VARCHAR(24),          -- WEAPON | ARMOR | ACCESSORY | ARTIFACT
    status      VARCHAR(16) NOT NULL DEFAULT 'BAG', -- BAG | EQUIPPED | LISTED
    extra_data  JSONB       NOT NULL DEFAULT '{}'::jsonb,
    version     INT         NOT NULL DEFAULT 0,
    updated_at  TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX idx_player_items_player_status ON player_items(player_id, status);

-- 4. 探索记录与组队秘境解锁表
CREATE TABLE player_region_progress (
    id                    BIGSERIAL PRIMARY KEY,
    player_id             BIGINT      NOT NULL REFERENCES players(id),
    region_code           VARCHAR(64) NOT NULL,
    secret_unlocked       BOOLEAN     NOT NULL DEFAULT FALSE,
    unlocked_at           TIMESTAMPTZ,
    explore_count         INT         NOT NULL DEFAULT 0,
    triggered_once_events JSONB       NOT NULL DEFAULT '[]'::jsonb,
    pending_event         JSONB,
    extra_meta            JSONB       NOT NULL DEFAULT '{}'::jsonb,
    updated_at            TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_player_region UNIQUE (player_id, region_code)
);

-- 5. 已学功法与战斗神通表
CREATE TABLE player_skills (
    id                  BIGSERIAL PRIMARY KEY,
    player_id           BIGINT      NOT NULL REFERENCES players(id),
    skill_code          VARCHAR(64) NOT NULL,
    level               INT         NOT NULL DEFAULT 1,
    proficiency         INT         NOT NULL DEFAULT 0,
    is_main_cultivation BOOLEAN     NOT NULL DEFAULT FALSE,
    combat_slot         SMALLINT    CHECK (combat_slot BETWEEN 1 AND 4),
    CONSTRAINT uq_player_skill UNIQUE (player_id, skill_code)
);

-- 6. 聊天与系统播报记录表
CREATE TABLE chat_messages (
    id          BIGSERIAL PRIMARY KEY,
    channel     VARCHAR(16)  NOT NULL, -- WORLD | SECT | TEAM | SYSTEM
    target_id   BIGINT,
    sender_id   BIGINT,
    sender_name VARCHAR(24)  NOT NULL,
    content     VARCHAR(500) NOT NULL,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);
CREATE INDEX idx_chat_channel_time ON chat_messages(channel, target_id, created_at DESC);

-- 7. 资源审计流水表
CREATE TABLE economy_logs (
    id           BIGSERIAL PRIMARY KEY,
    player_id    BIGINT      NOT NULL,
    source_type  VARCHAR(32) NOT NULL, -- IDLE | EXPLORE | BATTLE_LOOT | BATTLE_POTION | BREAKTHROUGH | GM
    delta_stones BIGINT      NOT NULL DEFAULT 0,
    item_changes JSONB       NOT NULL DEFAULT '[]'::jsonb,
    created_at   TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX idx_economy_player_time ON economy_logs(player_id, created_at DESC);

-- Additional integrity checks preserve every column, default, constraint and
-- index from EXECUTION_PLAN.md section 4.3. Static codes are validated by the
-- game-data registry rather than foreign keys to nonexistent config tables.
ALTER TABLE users
    ADD CONSTRAINT ck_users_role CHECK (role IN ('PLAYER', 'GM'));

ALTER TABLE players
    ADD CONSTRAINT ck_players_realm_order CHECK (realm_order >= 1),
    ADD CONSTRAINT ck_players_stamina_bounds CHECK (max_stamina > 0 AND stamina <= max_stamina),
    ADD CONSTRAINT ck_players_hp_bounds CHECK (max_hp > 0 AND hp BETWEEN 0 AND max_hp),
    ADD CONSTRAINT ck_players_mp_bounds CHECK (max_mp >= 0 AND mp BETWEEN 0 AND max_mp),
    ADD CONSTRAINT ck_players_stats CHECK (atk >= 0 AND def >= 0 AND spd > 0),
    ADD CONSTRAINT ck_players_version CHECK (version >= 0),
    ADD CONSTRAINT ck_players_flags_object CHECK (jsonb_typeof(flags) = 'object');

ALTER TABLE player_items
    ADD CONSTRAINT ck_player_items_category CHECK (category IN ('ELIXIR', 'EQUIP', 'MATERIAL', 'TOKEN')),
    ADD CONSTRAINT ck_player_items_status CHECK (status IN ('BAG', 'EQUIPPED', 'LISTED')),
    ADD CONSTRAINT ck_player_items_slot CHECK (equip_slot IS NULL OR equip_slot IN ('WEAPON', 'ARMOR', 'ACCESSORY', 'ARTIFACT')),
    ADD CONSTRAINT ck_player_items_equipped CHECK (status <> 'EQUIPPED' OR (category = 'EQUIP' AND equip_slot IS NOT NULL AND quantity = 1)),
    ADD CONSTRAINT ck_player_items_version CHECK (version >= 0),
    ADD CONSTRAINT ck_player_items_extra_object CHECK (jsonb_typeof(extra_data) = 'object');

-- Bag items may share a template and equipment slot; only worn slots are unique.
CREATE UNIQUE INDEX uq_player_items_equipped_slot
    ON player_items(player_id, equip_slot) WHERE status = 'EQUIPPED';

ALTER TABLE player_region_progress
    ADD CONSTRAINT ck_player_region_explore_count CHECK (explore_count >= 0),
    ADD CONSTRAINT ck_player_region_once_array CHECK (jsonb_typeof(triggered_once_events) = 'array'),
    ADD CONSTRAINT ck_player_region_pending_object CHECK (pending_event IS NULL OR jsonb_typeof(pending_event) = 'object'),
    ADD CONSTRAINT ck_player_region_extra_object CHECK (jsonb_typeof(extra_meta) = 'object');

ALTER TABLE player_skills
    ADD CONSTRAINT ck_player_skills_level CHECK (level >= 1),
    ADD CONSTRAINT ck_player_skills_proficiency CHECK (proficiency >= 0),
    ADD CONSTRAINT ck_player_skills_main_slot CHECK (NOT is_main_cultivation OR combat_slot IS NULL);

CREATE UNIQUE INDEX uq_player_skills_combat_slot
    ON player_skills(player_id, combat_slot) WHERE combat_slot IS NOT NULL;
CREATE UNIQUE INDEX uq_player_skills_main_cultivation
    ON player_skills(player_id) WHERE is_main_cultivation;

ALTER TABLE chat_messages
    ADD CONSTRAINT ck_chat_messages_channel CHECK (channel IN ('WORLD', 'SECT', 'TEAM', 'SYSTEM'));

-- Audit rows intentionally retain the original non-FK player_id definition.
-- Leave source_type extensible for later item/equipment and social operations.
ALTER TABLE economy_logs
    ADD CONSTRAINT ck_economy_logs_item_array CHECK (jsonb_typeof(item_changes) = 'array');
