-- For databases that already have the users.role column (created from the previous schema
-- or upgraded with add-manager-role.sql). Back up first. Run once.
-- If users has no role column yet, run add-manager-role.sql before this file.
-- Do not run on a database created from the current schema.sql and tenant-features.sql.
USE boarding_system;

-- Staff roles and per-account permissions
ALTER TABLE users DROP CHECK users_role_check;
ALTER TABLE users
    ADD COLUMN permissions VARCHAR(255) NOT NULL DEFAULT '',
    ADD CONSTRAINT users_role_check CHECK (role IN ('tenant', 'staff', 'manager', 'admin'));

-- Room type and capacity. Existing rooms keep working: capacity starts at the number of
-- tenants already in the room (at least 1), so no room is over its limit after the upgrade.
ALTER TABLE rooms
    ADD COLUMN room_type VARCHAR(20) NOT NULL DEFAULT 'Standard',
    ADD COLUMN capacity INT NOT NULL DEFAULT 1,
    ADD CONSTRAINT rooms_type_check CHECK (room_type IN ('Standard', 'Premium')),
    ADD CONSTRAINT rooms_capacity_check CHECK (capacity BETWEEN 1 AND 20);
UPDATE rooms r SET capacity = LEAST(20, GREATEST(1, (SELECT COUNT(*) FROM tenant_rooms t WHERE t.room_id = r.id)));

-- Rent rule: monthly_rent is per room for a private room (capacity 1) and PER PERSON for a shared room.
-- If you had entered the whole-room price for any shared room, convert it once (uncomment, run once):
-- UPDATE rooms SET monthly_rent = ROUND(monthly_rent / capacity, 2) WHERE capacity > 1;

-- Audit history
CREATE TABLE IF NOT EXISTS audit_log (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    occurred_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    actor_email VARCHAR(254) NOT NULL,
    action VARCHAR(60) NOT NULL,
    details VARCHAR(500) NOT NULL DEFAULT '',
    INDEX audit_log_occurred_idx (occurred_at)
) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;

-- Make the first administrator (register the account in the app first):
-- UPDATE users SET role = 'admin' WHERE email = 'admin@example.com';
