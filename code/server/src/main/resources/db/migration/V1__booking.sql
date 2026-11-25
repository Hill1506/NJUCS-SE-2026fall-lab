CREATE TABLE hotel (
  id BIGSERIAL PRIMARY KEY,
  name VARCHAR(120) NOT NULL,
  city VARCHAR(60) NOT NULL,
  address VARCHAR(200) NOT NULL
);
CREATE TABLE account (
  id BIGSERIAL PRIMARY KEY,
  username VARCHAR(40) NOT NULL UNIQUE,
  password_hash VARCHAR(100) NOT NULL,
  role VARCHAR(12) NOT NULL CHECK (role IN ('CUSTOMER','FRONTDESK','MANAGER','ADMIN')),
  hotel_id BIGINT REFERENCES hotel,
  failures INTEGER NOT NULL DEFAULT 0,
  locked_until TIMESTAMPTZ,
  CHECK ((role IN ('FRONTDESK','MANAGER')) = (hotel_id IS NOT NULL))
);
CREATE TABLE login_session (
  token_hash CHAR(64) PRIMARY KEY,
  account_id BIGINT NOT NULL REFERENCES account,
  expires_at TIMESTAMPTZ NOT NULL
);
CREATE TABLE room_type (
  id BIGSERIAL PRIMARY KEY,
  hotel_id BIGINT NOT NULL REFERENCES hotel,
  name VARCHAR(80) NOT NULL,
  capacity INTEGER NOT NULL CHECK (capacity > 0),
  penalty_percent INTEGER NOT NULL DEFAULT 50 CHECK (penalty_percent BETWEEN 0 AND 100)
);
CREATE TABLE room_type_day (
  room_type_id BIGINT NOT NULL REFERENCES room_type,
  stay_date DATE NOT NULL,
  price NUMERIC(12,2) NOT NULL CHECK (price >= 0),
  total INTEGER NOT NULL CHECK (total >= 0),
  occupied INTEGER NOT NULL DEFAULT 0 CHECK (occupied >= 0 AND occupied <= total),
  stopped BOOLEAN NOT NULL DEFAULT FALSE,
  PRIMARY KEY (room_type_id, stay_date)
);
CREATE TABLE booking (
  id BIGSERIAL PRIMARY KEY,
  account_id BIGINT NOT NULL REFERENCES account,
  room_type_id BIGINT NOT NULL REFERENCES room_type,
  check_in DATE NOT NULL,
  check_out DATE NOT NULL CHECK (check_out > check_in),
  rooms INTEGER NOT NULL CHECK (rooms BETWEEN 1 AND 3),
  guests INTEGER NOT NULL CHECK (guests > 0),
  contact_name VARCHAR(60) NOT NULL,
  phone VARCHAR(20) NOT NULL,
  guest_names VARCHAR(300) NOT NULL,
  amount NUMERIC(12,2) NOT NULL CHECK (amount >= 0),
  snapshot JSONB NOT NULL,
  state VARCHAR(20) NOT NULL CHECK (state IN ('PENDING_PAYMENT','PENDING_CONFIRM','CONFIRMED','CHECKED_IN','CANCELLED','COMPLETED','NO_SHOW')),
  version INTEGER NOT NULL DEFAULT 0,
  created_at TIMESTAMPTZ NOT NULL,
  deadline TIMESTAMPTZ,
  cancel_deadline TIMESTAMPTZ NOT NULL,
  penalty_percent INTEGER NOT NULL
);
CREATE INDEX booking_owner ON booking(account_id, id);
CREATE INDEX booking_expiry ON booking(deadline) WHERE state IN ('PENDING_PAYMENT','PENDING_CONFIRM');
CREATE TABLE night_allocation (
  booking_id BIGINT NOT NULL REFERENCES booking,
  stay_date DATE NOT NULL,
  rooms INTEGER NOT NULL,
  released BOOLEAN NOT NULL DEFAULT FALSE,
  PRIMARY KEY (booking_id, stay_date)
);
CREATE TABLE stay_detail (
  id BIGSERIAL PRIMARY KEY,
  booking_id BIGINT NOT NULL REFERENCES booking,
  ordinal INTEGER NOT NULL,
  state VARCHAR(20) NOT NULL DEFAULT 'PENDING',
  UNIQUE (booking_id, ordinal)
);
CREATE TABLE payment (
  id BIGSERIAL PRIMARY KEY,
  booking_id BIGINT NOT NULL UNIQUE REFERENCES booking,
  amount NUMERIC(12,2) NOT NULL,
  paid_at TIMESTAMPTZ NOT NULL
);
CREATE TABLE refund (
  id BIGSERIAL PRIMARY KEY,
  booking_id BIGINT NOT NULL UNIQUE REFERENCES booking,
  amount NUMERIC(12,2) NOT NULL CHECK (amount >= 0),
  state VARCHAR(12) NOT NULL DEFAULT 'PENDING',
  completed_at TIMESTAMPTZ
);
CREATE TABLE request_result (
  account_id BIGINT NOT NULL REFERENCES account,
  request_id UUID NOT NULL,
  fingerprint CHAR(64) NOT NULL,
  result JSONB NOT NULL,
  created_at TIMESTAMPTZ NOT NULL,
  PRIMARY KEY (account_id, request_id)
);
CREATE TABLE audit_log (
  id BIGSERIAL PRIMARY KEY,
  actor_id BIGINT REFERENCES account,
  action VARCHAR(50) NOT NULL,
  target_id BIGINT,
  detail VARCHAR(300) NOT NULL,
  occurred_at TIMESTAMPTZ NOT NULL
);
