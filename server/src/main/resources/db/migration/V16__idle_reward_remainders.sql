ALTER TABLE players
    ADD COLUMN idle_exp_remainder NUMERIC NOT NULL DEFAULT 0 CHECK (idle_exp_remainder >= 0 AND idle_exp_remainder < 1),
    ADD COLUMN idle_stones_remainder NUMERIC NOT NULL DEFAULT 0 CHECK (idle_stones_remainder >= 0 AND idle_stones_remainder < 1);
