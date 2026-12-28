ALTER TABLE account ADD COLUMN display_name VARCHAR(80);
ALTER TABLE account ADD COLUMN status VARCHAR(8) NOT NULL DEFAULT 'active'
    CHECK (status IN ('active', 'disabled'));
ALTER TABLE account ALTER COLUMN password_hash TYPE VARCHAR(255);

CREATE TABLE system_state (
    singleton INTEGER PRIMARY KEY CHECK (singleton = 1),
    initial_admin_id BIGINT UNIQUE REFERENCES account(id)
);
INSERT INTO system_state(singleton) VALUES (1);
