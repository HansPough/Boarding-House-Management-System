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

### Upgrading an existing database

Back up first, then run whichever of these your database has not had yet, in this order. Each runs once and must not be run on a database created from the current `db/schema.sql` and `db/tenant-features.sql`:

1. `db/add-manager-role.sql` adds `users.role`. Skip it if `users` already has a `role` column.
2. `db/upgrade-rooms-staff-audit.sql` adds staff roles and permissions, room type and capacity (existing rooms start with a capacity equal to the number of tenants already in them), and the `audit_log` table.
3. `db/upgrade-security-rent-requests.sql` adds account safety (turn off, forced password change, lockout), the move-in date and monthly `rent_charges`, and request priority and staff notes. Existing tenants are charged from the month you run it, so no past debt appears; correct a move-in date on the Tenants tab to charge from earlier.

After creating or upgrading the account schema, run `mysql -u <admin-user> -p boarding_system < db/tenant-features.sql` to create the tenant tables. For an existing database, check that `users.email` has the same type, character set and collation as `tenant_rooms.user_email` in the script before applying it. Back up and adapt the schema if necessary. The script does not populate rooms or payments.

## Roles, rooms and the history

Every account has a role:

| Role | What it can do |
| --- | --- |
| tenant | The tenant dashboard: choose a free room, see payments, submit maintenance requests. New sign-ups are always tenants. |
| staff | Only the areas it was given: manage rooms, assign rooms, record payments, handle maintenance requests, view history. |
| manager | All five areas above. Cannot manage accounts. |
| admin | Everything a manager can do, plus the **Accounts** tab: see every tenant and staff account, create staff and manager accounts, and change anyone's access. |

Every staff role opens the same dashboard, which shows only the tabs and totals that account may use. Permissions are read from the database on every action, so a change takes effect immediately.

### The first administrator

Administrators cannot be created from the app. Register the account in the app, then promote it once in MySQL:

```sql
USE boarding_system;
UPDATE users SET role = 'admin' WHERE email = 'admin@example.com';
```

From then on the admin creates staff and managers on the **Accounts** tab (email, username, a temporary password, a role and, for staff, which permissions they get) or changes an existing account's access. Admin accounts and your own account cannot be changed from the app.

### Rooms: type, capacity and who can choose

- Each room has a **type** (Standard or Premium), a **capacity** from 1 to 20 and its own monthly rent. Capacity 1 is a **private** room; 2 or more is **shared**.
- **Rent rule:** a private room is rented as a whole, so its rent is **per room**. A shared room's rent is **per person**: every tenant in it pays that amount. The single `rooms.monthly_rent` column holds whichever applies, and every screen labels it "per room" or "per person". If you had entered a whole-room price for shared rooms, convert them once (the command is in `db/upgrade-rooms-staff-audit.sql`).
- On the **Payments** tab, choosing a tenant fills in that tenant's own rent (never over an amount you have already typed). The dashboard shows *collected this month* next to *expected*, which is the room's rent counted once for every tenant placed in it.
- A room can never hold more tenants than its capacity. The limit is checked in the database transaction that places the tenant, with the room locked, so two people cannot take the last space at the same time. A room's capacity cannot be set below the number of tenants in it, and a room with tenants cannot be deleted.
- A tenant who has no room sees **Choose your room**: the rooms that still have space, filterable by type and private/shared. After choosing, only a manager (or staff allowed to assign rooms) can move them.

### History

Every change made through the app is written to `audit_log` in the same transaction as the change: who did it, what, and when. Rooms added, edited or deleted, rooms assigned, chosen or removed, payments recorded or deleted, request status changes, account creation and access changes. Staff with the *View history* permission see the latest 500 entries on the **History** tab. A change that fails writes nothing, and if the history line cannot be written the change is undone.

The dashboard guards the screens only. The desktop application connects to MySQL directly, so this does not protect the database from someone who holds its credentials. Give tenants' machines a database user with only the access the application needs. There is no online payment processing.

## Rent, balances and overdue

- Each tenant in a room is charged **once per month**, from the month they moved in, at the room's rent at that time (per room if private, per person if shared). Charges are created automatically when a dashboard loads and are stored, so changing a rent or moving someone later never rewrites what was already charged. Moving rooms in the middle of a month keeps that month's charge and uses the new rent from the next month.
- Rent is **due on the 1st** and counts as **overdue after the 5th**. Payments are applied to the **oldest unpaid month first**. A tenant who has left keeps what they still owe, but is not charged further.
- Payments recorded before a tenant's first charged month are ignored, so old records never turn into credit.
- The **Tenants** tab shows each tenant's move-in date, balance due and overdue amount (for staff allowed to record payments), and the dashboard totals *Overdue rent*. A manager can correct a move-in date; earlier charges are then removed. Tenants see their own balance and whether it is overdue.
- **Export balances (CSV)** and **Export payments (CSV)** save spreadsheet files that open in Excel or Google Sheets. Text that could run as a spreadsheet formula is defused.
- **Search** boxes filter the Tenants, Payments and History lists.

## Account safety

- **Temporary passwords.** Accounts an admin creates, and passwords an admin resets, must be changed at first login. Everyone can change their own password with the **Password** button in the header.
- **Reset password** (admin): sets a new random temporary password, clears any lockout, and shows it once. It is never stored in readable form or written to the history.
- **Lockout.** After 5 wrong passwords in a row an account is locked for 15 minutes, even for the right password. This protects against guessing; it does not hide whether an email exists beyond the normal "incorrect email or password" message.
- **Turn off / Turn on** (admin): a turned-off account cannot sign in and, for staff, loses access immediately. Nothing is deleted. A turned-off *tenant* is blocked at login; a tenant who is already signed in is only stopped when they next log in.
- Admin accounts and your own account cannot be changed from the app.

## Maintenance requests

Tenants choose a **priority** (Low, Normal or Urgent). Staff see urgent requests first within each status, can write a **note to the tenant**, and the tenant sees that note on the request.

## First-time use

1. Start MySQL 8.
2. Run the account and tenant SQL scripts.
3. Configure `BOARDING_DB_USER` and `BOARDING_DB_PASSWORD`.
4. Open the application and create an account from the Sign Up screen.
5. Promote one account to administrator with the `UPDATE users SET role = 'admin'` statement above.
6. Log in as the admin. On the Rooms tab add rooms (type, capacity, rent). On the Accounts tab create staff or manager accounts and choose what each may do.
7. Log in as a tenant: choose a free room, then see payments and submit maintenance requests.
8. Staff and managers assign rooms, record payments and update requests; the History tab shows who changed what.

## Troubleshooting

The login and tenant screens explain common setup problems in the window itself:

- *database settings are missing*: set `BOARDING_DB_USER` and `BOARDING_DB_PASSWORD`.
- *MySQL is not reachable*: start MySQL and check `BOARDING_DB_URL`. Connections give up after 8 seconds.
- *the database does not exist* or *required tables are missing*: run `db/schema.sql` and `db/tenant-features.sql`.
- *the tables are out of date*: on an older database run the upgrade scripts listed under *Upgrading an existing database*.
- *the configured MySQL user lacks the required permission*: grant the application user access to `boarding_system`.

Database work runs in the background, so the window stays responsive while it waits.

## Run and test

<!-- coderabbit-ai-generated:v1 -->

<!-- coderabbit-ai-generated-section:v1:db49ac96591577b8645283a419ff19f74ed7eb8545311653fd039231c72b9282 -->

Run `mvn javafx:run` on a machine with a graphical desktop. Run `mvn test` for the account, tenant, error-message, formatting and screen-wiring tests; they use an in-memory database, need no display and do not require MySQL. The wiring test fails if an FXML `fx:id`, handler or style class no longer matches its controller or `styles.css`. The application needs the MySQL server and both schema scripts above for actual use.

<!-- /coderabbit-ai-generated:v1 -->
