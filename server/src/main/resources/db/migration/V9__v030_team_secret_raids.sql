CREATE TABLE secret_teams (
    id BIGSERIAL PRIMARY KEY,
    team_code VARCHAR(12) NOT NULL UNIQUE,          -- 6位短房号，如 WC7K29，方便微信/语音报号
    region_code VARCHAR(48) NOT NULL,               -- secret_sword_tomb / secret_thunder_palace / ...
    title VARCHAR(40) NOT NULL,                     -- 队伍宣言（须过 ContentModerationService）
    leader_player_id BIGINT NOT NULL REFERENCES players(id) ON DELETE CASCADE,
    key_bearer_player_id BIGINT NOT NULL REFERENCES players(id) ON DELETE CASCADE,
    status VARCHAR(16) NOT NULL DEFAULT 'OPEN'      -- OPEN / IN_RAID / DISBANDED
        CHECK (status IN ('OPEN', 'IN_RAID', 'DISBANDED')),
    max_members INT NOT NULL DEFAULT 4 CHECK (max_members BETWEEN 2 AND 4),
    passcode VARCHAR(16),                           -- 可选 4 位私密暗号
    raid_state JSONB,                              -- 保存回合与指令，服务重启后可继续
    active_raid_id VARCHAR(64),                     -- 当前进行中的秘境战 ID
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_secret_teams_status ON secret_teams (status, region_code, created_at DESC);

-- 2. 队伍成员表（同一名存活修士同时最多加入 1 支活跃队伍）
CREATE TABLE secret_team_members (
    team_id BIGINT NOT NULL REFERENCES secret_teams(id) ON DELETE CASCADE,
    player_id BIGINT NOT NULL REFERENCES players(id) ON DELETE CASCADE,
    ready BOOLEAN NOT NULL DEFAULT FALSE,
    joined_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (team_id, player_id),
    CONSTRAINT uq_secret_team_member_player UNIQUE (player_id)
);

-- 3. 组队邀请表（有效期 3 分钟，支持离线拉取 + 在线 WS 推送）
CREATE TABLE secret_team_invites (
    id BIGSERIAL PRIMARY KEY,
    team_id BIGINT NOT NULL REFERENCES secret_teams(id) ON DELETE CASCADE,
    from_player_id BIGINT NOT NULL REFERENCES players(id) ON DELETE CASCADE,
    to_player_id BIGINT NOT NULL REFERENCES players(id) ON DELETE CASCADE,
    status VARCHAR(16) NOT NULL DEFAULT 'PENDING'
        CHECK (status IN ('PENDING', 'ACCEPTED', 'DECLINED', 'EXPIRED')),
    expires_at TIMESTAMPTZ NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_secret_team_invites_target ON secret_team_invites (to_player_id, status, expires_at DESC);

-- 4. 秘境 BOSS 战历史与首通战报（不外键强绑 players，确保玩家删号后战报仍留存）
CREATE TABLE secret_raid_logs (
    id BIGSERIAL PRIMARY KEY,
    raid_id VARCHAR(64) NOT NULL UNIQUE,
    region_code VARCHAR(48) NOT NULL,
    boss_code VARCHAR(48) NOT NULL,
    boss_name VARCHAR(64) NOT NULL,
    outcome VARCHAR(16) NOT NULL CHECK (outcome IN ('VICTORY', 'DEFEAT', 'RETREAT')),
    rounds INT NOT NULL,
    team_size INT NOT NULL,
    mvp_dao_name VARCHAR(32),
    summary_json JSONB NOT NULL,                    -- 队员道号、境界、伤害、治疗、护盾、掉落简报
    finished_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_secret_raid_logs_region ON secret_raid_logs (region_code, finished_at DESC);

-- V1 ck_chat_messages_channel already includes TEAM.
CREATE INDEX idx_raid_deadline ON secret_teams (((raid_state->>'roundDeadlineAt')::bigint)) WHERE status = 'IN_RAID';
