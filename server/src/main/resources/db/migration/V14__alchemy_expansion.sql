-- v0.9.0 expand alchemist ranks to 5 tiers.
ALTER TABLE players DROP CONSTRAINT IF EXISTS ck_players_alchemy_rank;
ALTER TABLE players ADD CONSTRAINT ck_players_alchemy_rank CHECK (
    alchemy_rank IN (
        'NONE',
        'JUNIOR_ALCHEMIST',
        'INTERMEDIATE_ALCHEMIST',
        'SENIOR_ALCHEMIST',
        'MASTER_ALCHEMIST',
        'GRANDMASTER_ALCHEMIST'
    )
);
