-- For databases created BEFORE the manager screen existed. Back up first.
-- Do not run this on a database created from the current db/schema.sql: it already has the column.
USE boarding_system;
ALTER TABLE users
    ADD COLUMN role VARCHAR(20) NOT NULL DEFAULT 'tenant',
    ADD CONSTRAINT users_role_check CHECK (role IN ('tenant', 'manager'));

-- Promote an account to manager (register it in the app first):
-- UPDATE users SET role = 'manager' WHERE email = 'manager@example.com';
