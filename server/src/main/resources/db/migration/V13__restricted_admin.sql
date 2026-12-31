-- Only standalone accounts can be provisioned for the back office.
ALTER TABLE users
    DROP CONSTRAINT ck_users_role,
    ADD CONSTRAINT ck_users_role CHECK (
        role IN ('PLAYER', 'GM') OR (role = 'ADMIN' AND linyan_game_id IS NULL)
    );
