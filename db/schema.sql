CREATE DATABASE IF NOT EXISTS boarding_system CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
USE boarding_system;
CREATE TABLE IF NOT EXISTS users (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    email VARCHAR(254) NOT NULL,
    username VARCHAR(100) NOT NULL,
    password VARCHAR(255) NOT NULL,
    role VARCHAR(20) NOT NULL DEFAULT 'tenant',
    permissions VARCHAR(255) NOT NULL DEFAULT '',
    active BOOLEAN NOT NULL DEFAULT TRUE,
    must_change_password BOOLEAN NOT NULL DEFAULT FALSE,
    failed_logins INT NOT NULL DEFAULT 0,
    locked_until TIMESTAMP NULL DEFAULT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY users_email_unique (email),
    UNIQUE KEY users_username_unique (username),
    CONSTRAINT users_role_check CHECK (role IN ('tenant', 'staff', 'manager', 'admin'))
) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
