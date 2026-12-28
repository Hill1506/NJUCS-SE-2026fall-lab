-- Course records reference real calendar rows. An existing manager-created day stays private.
CREATE TABLE public_calendar (
    singleton INTEGER PRIMARY KEY CHECK (singleton = 1),
    room_type_id BIGINT NOT NULL REFERENCES room_type(id) ON DELETE CASCADE
);
CREATE TABLE public_item (
    id BIGSERIAL PRIMARY KEY,
    room_type_id BIGINT NOT NULL,
    stay_date DATE NOT NULL,
    UNIQUE (room_type_id, stay_date),
    FOREIGN KEY (room_type_id, stay_date)
        REFERENCES room_type_day(room_type_id, stay_date) ON DELETE CASCADE
);
