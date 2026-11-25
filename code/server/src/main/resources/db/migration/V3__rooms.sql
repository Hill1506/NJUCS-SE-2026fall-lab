CREATE TABLE physical_room (
  id BIGSERIAL PRIMARY KEY,
  room_type_id BIGINT NOT NULL REFERENCES room_type,
  number VARCHAR(20) NOT NULL,
  state VARCHAR(12) NOT NULL DEFAULT 'CLEAN' CHECK (state IN ('CLEAN','OCCUPIED','DIRTY')),
  UNIQUE (room_type_id, number)
);
ALTER TABLE stay_detail ADD COLUMN room_id BIGINT REFERENCES physical_room;
CREATE UNIQUE INDEX room_one_active_stay ON stay_detail(room_id) WHERE state = 'CHECKED_IN';
