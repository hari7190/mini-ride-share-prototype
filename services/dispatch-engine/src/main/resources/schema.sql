-- Hibernate adds a CHECK listing the enum values when it creates this table, but
-- ddl-auto: update never extends it, so a new DispatchStatus would be rejected.
ALTER TABLE IF EXISTS ride_dispatch DROP CONSTRAINT IF EXISTS ride_dispatch_status_check;
