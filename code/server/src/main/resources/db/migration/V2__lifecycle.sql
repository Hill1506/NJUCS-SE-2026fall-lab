-- Preserve hotel decisions when later operations advance or cancel a booking.
ALTER TABLE booking ADD COLUMN hotel_accepted BOOLEAN;
