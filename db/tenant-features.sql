-- Run after the account schema (and upgrade-existing.sql for older installations).
-- Existing users.email must have the same type, character set and collation as
-- the user_email columns below; check your existing schema before applying.
CREATE TABLE IF NOT EXISTS rooms (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    room_number VARCHAR(50) NOT NULL UNIQUE,
    description VARCHAR(500) NOT NULL DEFAULT '',
    monthly_rent DECIMAL(10,2) NOT NULL, -- per room when capacity is 1, per person when the room is shared
    room_type VARCHAR(20) NOT NULL DEFAULT 'Standard',
    capacity INT NOT NULL DEFAULT 1,
    CHECK (monthly_rent >= 0),
    CONSTRAINT rooms_type_check CHECK (room_type IN ('Standard', 'Premium')),
    CONSTRAINT rooms_capacity_check CHECK (capacity BETWEEN 1 AND 20)
) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;

CREATE TABLE IF NOT EXISTS tenant_rooms (
    user_email VARCHAR(254) NOT NULL PRIMARY KEY,
    room_id BIGINT NOT NULL,
    moved_in_on DATE NOT NULL DEFAULT (CURRENT_DATE), -- rent is charged from the month of this date
    FOREIGN KEY (user_email) REFERENCES users(email),
    FOREIGN KEY (room_id) REFERENCES rooms(id)
) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;

CREATE TABLE IF NOT EXISTS rent_payments (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    user_email VARCHAR(254) NOT NULL,
    amount DECIMAL(10,2) NOT NULL,
    paid_on DATE NOT NULL,
    note VARCHAR(500) NOT NULL DEFAULT '',
    FOREIGN KEY (user_email) REFERENCES users(email),
    CHECK (amount > 0)
) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;

CREATE TABLE IF NOT EXISTS maintenance_requests (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    user_email VARCHAR(254) NOT NULL,
    description VARCHAR(1000) NOT NULL,
    status VARCHAR(30) NOT NULL DEFAULT 'Open',
    priority VARCHAR(10) NOT NULL DEFAULT 'Normal',
    staff_note VARCHAR(500) NOT NULL DEFAULT '',
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    FOREIGN KEY (user_email) REFERENCES users(email),
    CONSTRAINT maintenance_status_check CHECK (status IN ('Open', 'In Progress', 'Resolved', 'Closed')),
    CONSTRAINT maintenance_priority_check CHECK (priority IN ('Low', 'Normal', 'Urgent')),
    INDEX maintenance_requests_email_created_idx (user_email, created_at)
) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;

-- One rent charge per tenant per month, created automatically from the room's rent at the time.
-- Keeping them means a later rent change or room move never rewrites what was already charged.
CREATE TABLE IF NOT EXISTS rent_charges (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    user_email VARCHAR(254) NOT NULL,
    period DATE NOT NULL, -- the first day of the month charged
    amount DECIMAL(10,2) NOT NULL,
    room_number VARCHAR(50) NOT NULL DEFAULT '',
    FOREIGN KEY (user_email) REFERENCES users(email),
    UNIQUE KEY rent_charges_unique (user_email, period),
    CHECK (amount >= 0)
) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;

-- Who changed what, and when. Written in the same transaction as the change itself.
CREATE TABLE IF NOT EXISTS audit_log (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    occurred_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    actor_email VARCHAR(254) NOT NULL,
    action VARCHAR(60) NOT NULL,
    details VARCHAR(500) NOT NULL DEFAULT '',
    INDEX audit_log_occurred_idx (occurred_at)
) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
