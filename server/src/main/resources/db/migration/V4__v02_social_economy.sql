-- V4: v0.2 邮件、坊市、宗门、炼丹考核、内容合规与洞府自然调息

-- 1. 洞府气血/灵力懒恢复、炼丹师资质与违规自动禁言字段
ALTER TABLE players
    ADD COLUMN vitals_updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    ADD COLUMN alchemy_rank      VARCHAR(32) NOT NULL DEFAULT 'NONE', -- NONE | JUNIOR_ALCHEMIST
    ADD COLUMN muted_until       TIMESTAMPTZ,
    ADD CONSTRAINT ck_players_alchemy_rank CHECK (alchemy_rank IN ('NONE', 'JUNIOR_ALCHEMIST'));

-- 2. 山门飞书（邮件表）
CREATE TABLE mails (
    id           BIGSERIAL    PRIMARY KEY,
    receiver_id  BIGINT       NOT NULL REFERENCES players(id) ON DELETE CASCADE,
    mail_type    VARCHAR(32)  NOT NULL, -- SYSTEM | MARKET_PROCEEDS | MARKET_RETURN | SECT_NOTICE
    title        VARCHAR(80)  NOT NULL,
    content      VARCHAR(800) NOT NULL,
    attachments  JSONB        NOT NULL DEFAULT '{"spiritStones":0,"items":[]}'::jsonb,
    is_read      BOOLEAN      NOT NULL DEFAULT FALSE,
    is_claimed   BOOLEAN      NOT NULL DEFAULT FALSE,
    expires_at   TIMESTAMPTZ  NOT NULL,
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    CONSTRAINT ck_mails_type CHECK (mail_type IN ('SYSTEM', 'MARKET_PROCEEDS', 'MARKET_RETURN', 'SECT_NOTICE')),
    CONSTRAINT ck_mails_attachments_object CHECK (jsonb_typeof(attachments) = 'object')
);
CREATE INDEX idx_mails_receiver_time ON mails(receiver_id, created_at DESC, id DESC);
CREATE INDEX idx_mails_receiver_unread ON mails(receiver_id) WHERE NOT is_read OR NOT is_claimed;

-- 3. 山下坊市寄售单（seller_id / buyer_id 不强外键锁死，兼容死亡删号保留交易历史）
CREATE TABLE market_listings (
    id            BIGSERIAL    PRIMARY KEY,
    seller_id     BIGINT       NOT NULL,
    seller_name   VARCHAR(24)  NOT NULL,
    item_code     VARCHAR(64)  NOT NULL,
    category      VARCHAR(24)  NOT NULL,
    quantity      INT          NOT NULL CHECK (quantity > 0),
    item_snapshot JSONB        NOT NULL DEFAULT '{}'::jsonb,
    price_stones  BIGINT       NOT NULL CHECK (price_stones BETWEEN 1 AND 99999999),
    status        VARCHAR(20)  NOT NULL DEFAULT 'ACTIVE', -- ACTIVE | SOLD | CANCELLED | EXPIRED | CANCELLED_DEAD
    buyer_id      BIGINT,
    buyer_name    VARCHAR(24),
    tax_stones    BIGINT       NOT NULL DEFAULT 0 CHECK (tax_stones >= 0),
    version       INT          NOT NULL DEFAULT 0,
    expires_at    TIMESTAMPTZ  NOT NULL,
    sold_at       TIMESTAMPTZ,
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    CONSTRAINT ck_market_status CHECK (status IN ('ACTIVE', 'SOLD', 'CANCELLED', 'EXPIRED', 'CANCELLED_DEAD')),
    CONSTRAINT ck_market_snapshot_object CHECK (jsonb_typeof(item_snapshot) = 'object')
);
CREATE INDEX idx_market_active_browse ON market_listings(status, category, created_at DESC) WHERE status = 'ACTIVE';
CREATE INDEX idx_market_seller ON market_listings(seller_id, status, created_at DESC);
CREATE INDEX idx_market_expiry ON market_listings(expires_at) WHERE status = 'ACTIVE';

-- 4. 宗门表
CREATE TABLE sects (
    id                BIGSERIAL    PRIMARY KEY,
    name              VARCHAR(32)  NOT NULL UNIQUE,
    leader_id         BIGINT       NOT NULL REFERENCES players(id),
    level             INT          NOT NULL DEFAULT 1 CHECK (level BETWEEN 1 AND 5),
    member_cap        INT          NOT NULL DEFAULT 8 CHECK (member_cap > 0),
    spirit_vein_level INT          NOT NULL DEFAULT 1 CHECK (spirit_vein_level BETWEEN 1 AND 5),
    funds             BIGINT       NOT NULL DEFAULT 0 CHECK (funds >= 0),
    join_mode         VARCHAR(16)  NOT NULL DEFAULT 'APPROVAL', -- OPEN | APPROVAL
    notice            VARCHAR(300) NOT NULL DEFAULT '同门共修，大道可期。',
    version           INT          NOT NULL DEFAULT 0,
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    CONSTRAINT ck_sects_join_mode CHECK (join_mode IN ('OPEN', 'APPROVAL'))
);

-- 5. 宗门成员表
CREATE TABLE sect_members (
    id                BIGSERIAL   PRIMARY KEY,
    sect_id           BIGINT      NOT NULL REFERENCES sects(id) ON DELETE CASCADE,
    player_id         BIGINT      NOT NULL UNIQUE REFERENCES players(id) ON DELETE CASCADE,
    role              VARCHAR(16) NOT NULL DEFAULT 'DISCIPLE', -- LEADER | ELDER | DISCIPLE
    custom_title      VARCHAR(24) NOT NULL DEFAULT '内门弟子',
    contribution      BIGINT      NOT NULL DEFAULT 0 CHECK (contribution >= 0),
    last_checkin_date DATE,
    joined_at         TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT ck_sect_members_role CHECK (role IN ('LEADER', 'ELDER', 'DISCIPLE'))
);
CREATE INDEX idx_sect_members_sect ON sect_members(sect_id, role, contribution DESC);

-- 6. 宗门入社申请表
CREATE TABLE sect_applications (
    id          BIGSERIAL    PRIMARY KEY,
    sect_id     BIGINT       NOT NULL REFERENCES sects(id) ON DELETE CASCADE,
    player_id   BIGINT       NOT NULL REFERENCES players(id) ON DELETE CASCADE,
    message     VARCHAR(120) NOT NULL DEFAULT '',
    status      VARCHAR(16)  NOT NULL DEFAULT 'PENDING', -- PENDING | APPROVED | REJECTED | CANCELLED
    handled_by  BIGINT,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    handled_at  TIMESTAMPTZ,
    CONSTRAINT ck_sect_apps_status CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED', 'CANCELLED'))
);
CREATE UNIQUE INDEX uq_sect_app_pending ON sect_applications(sect_id, player_id) WHERE status = 'PENDING';

-- 7. 炼丹师考核试卷与成绩表（防作弊：答案仅存服务端，不返给前端）
CREATE TABLE alchemy_exams (
    id                 BIGSERIAL   PRIMARY KEY,
    player_id          BIGINT      NOT NULL REFERENCES players(id) ON DELETE CASCADE,
    target_rank        VARCHAR(32) NOT NULL DEFAULT 'JUNIOR_ALCHEMIST',
    questions_snapshot JSONB       NOT NULL, -- 10 题（5 现代化学 + 5 化学方程式）及打乱后选项与服务端正解
    status             VARCHAR(16) NOT NULL DEFAULT 'IN_PROGRESS', -- IN_PROGRESS | PASSED | FAILED | EXPIRED
    general_score      INT         NOT NULL DEFAULT 0,
    equation_score     INT         NOT NULL DEFAULT 0,
    total_score        INT         NOT NULL DEFAULT 0,
    expires_at         TIMESTAMPTZ NOT NULL,
    submitted_at       TIMESTAMPTZ,
    created_at         TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT ck_alchemy_exam_status CHECK (status IN ('IN_PROGRESS', 'PASSED', 'FAILED', 'EXPIRED'))
);
CREATE INDEX idx_alchemy_exams_player_time ON alchemy_exams(player_id, created_at DESC);

-- 8. 内容合规拦截审计日志表（保留审计记录，不强外键锁死以兼容死亡删号）
CREATE TABLE moderation_logs (
    id              BIGSERIAL    PRIMARY KEY,
    user_id         BIGINT       NOT NULL,
    player_id       BIGINT,
    scene           VARCHAR(24)  NOT NULL, -- WORLD_CHAT | SECT_CHAT | DAO_NAME | SECT_NAME | SECT_NOTICE | SECT_APP
    category        VARCHAR(24)  NOT NULL, -- PORN | EXPLICIT | VIOLENCE | GREY_MARKET | AD | LINK | POLITICS
    matched_rule    VARCHAR(120) NOT NULL,
    content_excerpt VARCHAR(200) NOT NULL,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);
CREATE INDEX idx_moderation_player_time ON moderation_logs(player_id, created_at DESC);

CREATE UNIQUE INDEX uq_alchemy_in_progress ON alchemy_exams(player_id) WHERE status = 'IN_PROGRESS';
CREATE INDEX idx_market_buyer ON market_listings(buyer_id, sold_at DESC) WHERE status = 'SOLD';
CREATE INDEX idx_sect_apps_player ON sect_applications(player_id);
