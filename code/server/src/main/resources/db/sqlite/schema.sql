CREATE TABLE IF NOT EXISTS account (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    username TEXT NOT NULL UNIQUE,
    display_name TEXT,
    password_hash TEXT NOT NULL,
    role TEXT NOT NULL CHECK (role IN ('ADMIN', 'CUSTOMER')),
    status TEXT NOT NULL DEFAULT 'active' CHECK (status IN ('active', 'disabled')),
    hotel_id INTEGER,
    failures INTEGER NOT NULL DEFAULT 0,
    locked_until INTEGER
);

CREATE TABLE IF NOT EXISTS system_state (
    singleton INTEGER PRIMARY KEY CHECK (singleton = 1),
    initial_admin_id INTEGER UNIQUE REFERENCES account(id)
);
INSERT INTO system_state(singleton) VALUES (1) ON CONFLICT(singleton) DO NOTHING;

CREATE TABLE IF NOT EXISTS login_session (
    token_hash TEXT PRIMARY KEY,
    account_id INTEGER NOT NULL REFERENCES account(id),
    expires_at INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS session_account ON login_session(account_id);

CREATE TABLE IF NOT EXISTS audit_log (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    actor_id INTEGER REFERENCES account(id),
    action TEXT NOT NULL,
    target_id INTEGER,
    detail TEXT NOT NULL,
    occurred_at INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS hotel (
    id INTEGER PRIMARY KEY,
    name TEXT NOT NULL,
    city TEXT NOT NULL,
    address TEXT NOT NULL
);
CREATE TABLE IF NOT EXISTS room_type (
    id INTEGER PRIMARY KEY,
    hotel_id INTEGER NOT NULL REFERENCES hotel(id),
    name TEXT NOT NULL,
    capacity INTEGER NOT NULL CHECK (capacity > 0),
    penalty_percent INTEGER NOT NULL CHECK (penalty_percent BETWEEN 0 AND 100)
);
-- SQLite stores integer cents, PostgreSQL keeps its existing NUMERIC price in yuan.
CREATE TABLE IF NOT EXISTS room_type_day (
    room_type_id INTEGER NOT NULL REFERENCES room_type(id),
    stay_date TEXT NOT NULL,
    price INTEGER NOT NULL CHECK (typeof(price)='integer' AND price BETWEEN 0 AND 1000000),
    total INTEGER NOT NULL CHECK (total >= 0),
    occupied INTEGER NOT NULL DEFAULT 0 CHECK (occupied BETWEEN 0 AND total),
    stopped INTEGER NOT NULL DEFAULT 0 CHECK (stopped IN (0,1)),
    PRIMARY KEY (room_type_id, stay_date)
);
-- Course records reference real calendar rows. An existing manager-created day stays private.
CREATE TABLE IF NOT EXISTS public_calendar (
    singleton INTEGER PRIMARY KEY CHECK (singleton = 1),
    room_type_id INTEGER NOT NULL REFERENCES room_type(id) ON DELETE CASCADE
);
CREATE TABLE IF NOT EXISTS public_item (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    room_type_id INTEGER NOT NULL,
    stay_date TEXT NOT NULL,
    UNIQUE (room_type_id, stay_date),
    FOREIGN KEY (room_type_id, stay_date)
        REFERENCES room_type_day(room_type_id, stay_date) ON DELETE CASCADE
);
