-- Display-only sect identity and deterministic cultivation ranking.
ALTER TABLE players
    ADD COLUMN sect_name VARCHAR(32) NOT NULL DEFAULT '散修',
    ADD COLUMN sect_title VARCHAR(24) NOT NULL DEFAULT '无门无派';
CREATE INDEX idx_players_ranking ON players (realm_order DESC, exp DESC, id ASC);

-- Historical accounts deliberately keep NULL registration IPs.
ALTER TABLE users
    ADD COLUMN registered_ip VARCHAR(64),
    ADD COLUMN last_login_ip VARCHAR(64);
CREATE UNIQUE INDEX uq_users_registered_ip
    ON users (registered_ip) WHERE registered_ip IS NOT NULL;
