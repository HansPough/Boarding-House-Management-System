<!-- coderabbit-ai-generated:v1 -->

# Boarding House Management System

<!-- coderabbit-ai-generated:v1 -->

<!-- coderabbit-ai-generated-section:v1:ab0cc716bde9af1b0758085575b2a8679ea8d608d0ff5d7b3c9108f282068982 -->

A JavaFX desktop application for a boarding house. Tenants register, log in, and see their room, recorded rent payments and maintenance requests. Managers log in to a separate screen to manage rooms, assign tenants, record payments and update maintenance requests. Amounts are in Philippine pesos (₱). Payments are records only; the app does not process payments.

<!-- /coderabbit-ai-generated:v1 -->

## Requirements

- JDK 17 or newer and Maven 3.8 or newer.
- MySQL 8 and a database user with access to `boarding_system`.

## Database setup

For a new database, run `mysql -u <admin-user> -p < db/schema.sql`, then grant an application user access to the `boarding_system` database. The schema defines unique email and username fields and a `role` (`tenant` or `manager`) for each account.

For an existing `users` table, first back up the database. Check for duplicate or NULL email and username values and resolve them. Inspect the existing columns and indexes, then adapt and run `db/upgrade-existing.sql` if needed. The migration widens the password column and adds uniqueness constraints; it must not be run against the new schema. Existing SHA-256 password hashes are upgraded after successful login. Their original platform character encoding must match the current Java default encoding for non-ASCII passwords.

<!-- coderabbit-ai-generated:v1 -->

<!-- coderabbit-ai-generated-section:v1:15dd654965f0c350022b19147bcace7f149201fe79b456f010d0c04dfcfaa91b -->

If the database was created before the manager screen existed, back it up and run `db/add-manager-role.sql` once to add the `users.role` column. Do not run it on a database created from the current `db/schema.sql`.

After creating or upgrading the account schema, run `mysql -u <admin-user> -p boarding_system < db/tenant-features.sql` to create the tenant tables. For an existing database, check that `users.email` has the same type, character set and collation as `tenant_rooms.user_email` in the script before applying it. Back up and adapt the schema if necessary. The script does not populate rooms or payments.

## Manager screen

New accounts are always tenants. To make a manager, register the account in the app, then promote it once in MySQL:

```sql
USE boarding_system;
UPDATE users SET role = 'manager' WHERE email = 'manager@example.com';
```

Logging in with that account opens the manager dashboard, which shows tenant, room, open-request and this-month-collected totals and has four tabs:

- **Maintenance requests**: filter by status, read a request in full, and set it to `Open`, `In Progress`, `Resolved` or `Closed`. Open requests are listed first.
- **Tenants**: see every registered tenant and assign, move or remove their room.
- **Rooms**: add rooms, edit number, rent and description, and delete rooms that have no tenants.
- **Payments**: record a rent payment for a tenant (amount, date received, note) and delete a mistaken record.

Every manager action re-checks the manager role in the database. The desktop application connects to MySQL directly, so this protects the screens, not the database from someone who holds its credentials. Give tenants' machines a database user with only the access the application needs. The tenant screen shows only the logged-in email's records. There is no online payment processing.

The desktop application connects directly to the database using the configured database account. The app's screen filters are not a security boundary against someone with access to those credentials; use a server with per-user authorization before exposing this to untrusted users.

Set these environment variables before starting the application:

<!-- /coderabbit-ai-generated:v1 -->

- `BOARDING_DB_USER`: the database user.
- `BOARDING_DB_PASSWORD`: the database password (an empty value is allowed).
- `BOARDING_DB_URL`: optional JDBC URL; defaults to `jdbc:mysql://localhost:3306/boarding_system`.

The application also reads these settings from `%USERPROFILE%\.boarding-house\database.properties` (the same property names, one `NAME=value` per line), so it still works when the IDE was opened before the environment variables were added.

Business rules:

- An email is the login identifier and is stored and matched in lowercase.
- A username must be unique and contain 1 to 100 characters.
- A password must contain 8 to 256 characters.
- One registered user can be assigned one room; several tenants may share a room. A room with tenants cannot be deleted.
- Rent payments are records only; the application does not collect or process payments.
- Maintenance requests begin as `Open` and may be changed by a manager to `In Progress`, `Resolved`, or `Closed`.
- Tenants can only view their own room, payments, and maintenance requests.

The manager screen covers all of the following; the SQL is only needed for scripting or bulk loading. Example room assignment after registering an account:

```sql
USE boarding_system;

INSERT INTO rooms (room_number, description, monthly_rent)
VALUES ('101', 'Ground-floor room', 2500.00);

INSERT INTO tenant_rooms (user_email, room_id)
VALUES (
    'tenant@example.com',
    (SELECT id FROM rooms WHERE room_number = '101')
);

INSERT INTO rent_payments (user_email, amount, paid_on, note)
VALUES ('tenant@example.com', 2500.00, '2026-12-01', 'December rent');
```

Use the exact email entered during registration. The application normalizes it to lowercase.

Example maintenance-status update:

```sql
USE boarding_system;
UPDATE maintenance_requests
SET status = 'Resolved'
WHERE id = 1;
```

## First-time use

1. Start MySQL 8.
2. Run the account and tenant SQL scripts.
3. Configure `BOARDING_DB_USER` and `BOARDING_DB_PASSWORD`.
4. Open the application and create an account from the Sign Up screen.
5. Promote one account to manager with the `UPDATE users SET role = 'manager'` statement above.
6. Log in as the manager, add rooms on the Rooms tab, assign tenants on the Tenants tab, and record payments on the Payments tab.
7. Log in as a tenant to see the room and payments on the tenant dashboard.
8. Submit a maintenance request from the tenant dashboard; the manager updates its status on the Maintenance requests tab.

## Troubleshooting

The login and tenant screens explain common setup problems in the window itself:

- *database settings are missing*: set `BOARDING_DB_USER` and `BOARDING_DB_PASSWORD`.
- *MySQL is not reachable*: start MySQL and check `BOARDING_DB_URL`. Connections give up after 8 seconds.
- *the database does not exist* or *required tables are missing*: run `db/schema.sql` and `db/tenant-features.sql`.
- *the tables are out of date*: on an older database run `db/add-manager-role.sql` (see Database setup).
- *the configured MySQL user lacks the required permission*: grant the application user access to `boarding_system`.

Database work runs in the background, so the window stays responsive while it waits.

## Run and test

<!-- coderabbit-ai-generated:v1 -->

<!-- coderabbit-ai-generated-section:v1:db49ac96591577b8645283a419ff19f74ed7eb8545311653fd039231c72b9282 -->

Run `mvn javafx:run` on a machine with a graphical desktop. Run `mvn test` for the account, tenant, error-message, formatting and screen-wiring tests; they use an in-memory database, need no display and do not require MySQL. The wiring test fails if an FXML `fx:id`, handler or style class no longer matches its controller or `styles.css`. The application needs the MySQL server and both schema scripts above for actual use.

<!-- /coderabbit-ai-generated:v1 -->
