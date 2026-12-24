-- For databases that already ran upgrade-rooms-staff-audit.sql. Back up first. Run once.
-- Do not run on a database created from the current schema.sql and tenant-features.sql.
USE boarding_system;

-- Security: turn accounts off, force a password change, lock out repeated failures
ALTER TABLE users
    ADD COLUMN active BOOLEAN NOT NULL DEFAULT TRUE,
    ADD COLUMN must_change_password BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN failed_logins INT NOT NULL DEFAULT 0,
    ADD COLUMN locked_until TIMESTAMP NULL DEFAULT NULL;

-- Rent: when each tenant moved in, and one charge per tenant per month.
-- Existing tenants start being charged from the month you run this, so no past debt appears.
-- To charge from an earlier date, correct the move-in date on the Tenants tab afterwards.
ALTER TABLE tenant_rooms ADD COLUMN moved_in_on DATE NOT NULL DEFAULT (CURRENT_DATE);
CREATE TABLE IF NOT EXISTS rent_charges (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    user_email VARCHAR(254) NOT NULL,
    period DATE NOT NULL,
    amount DECIMAL(10,2) NOT NULL,
    room_number VARCHAR(50) NOT NULL DEFAULT '',
    FOREIGN KEY (user_email) REFERENCES users(email),
    UNIQUE KEY rent_charges_unique (user_email, period),
    CHECK (amount >= 0)
) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;

-- Maintenance: priority, and a note from staff that the tenant can read
ALTER TABLE maintenance_requests
    ADD COLUMN priority VARCHAR(10) NOT NULL DEFAULT 'Normal',
    ADD COLUMN staff_note VARCHAR(500) NOT NULL DEFAULT '',
    ADD CONSTRAINT maintenance_priority_check CHECK (priority IN ('Low', 'Normal', 'Urgent'));
