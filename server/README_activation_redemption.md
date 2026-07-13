# Activation Code Redemption Security

The Android app must not generate, validate, or redeem activation codes locally. Production redemption goes through this server and the PostgreSQL function in `migrations/001_activation_codes.sql`.

## Setup

1. Create a PostgreSQL database.
2. Apply `migrations/001_activation_codes.sql`.
3. Install server dependencies:

```bash
cd server
npm install
```

4. Configure environment variables:

```bash
DATABASE_URL=postgres://USER:PASSWORD@HOST:5432/DATABASE
PORT=3000
```

5. Start the activation server:

```bash
npm start
```

The API will expose:

```text
POST /api/activation/redeem
GET /health
```

## Android Configuration

Add the deployed server base URL to the Android project `local.properties` before building the APK:

```properties
ACTIVATION_API_BASE_URL=https://your-domain.com
```

For an emulator calling a server running on the development PC, use:

```properties
ACTIVATION_API_BASE_URL=http://10.0.2.2:3000
```

## API Request

The client sends:

```json
{
  "code": "ABCD1234",
  "user_id": "server-or-install-user-id",
  "device_id": "android-device-id",
  "install_id": "stable-install-id",
  "request_id": "uuid-per-redemption-request"
}
```

The client never sends `duration_days`. Subscription duration is read only from `activation_codes.duration_days` in the database.

## Server Flow

1. Normalize code on the server with `normalize_activation_code`.
2. Reserve `request_id` in `activation_redemptions` using a unique index.
3. Atomically claim the activation code with `UPDATE ... WHERE code = ? AND status = 'unused' ... RETURNING duration_days`.
4. Lock the user's subscription row with `FOR UPDATE`.
5. Extend from `max(current_expire_at, now()) + duration_days`.
6. Mark the redemption success in the same transaction.
7. Roll back everything if any step fails.

## Generate Activation Codes

After migration is applied, create codes on the server:

```bash
npm run create-code -- 30 10
npm run create-code -- 90 5
npm run create-code -- 180 5 2026-12-31T15:59:59Z
```

Arguments are `<duration_days> [count] [expires_at_iso]`.

## Response Codes

- `success`
- `used`
- `invalid_code`
- `expired`
- `disabled`
- `rate_limited`
- `missing_request_id`

## Required Tests

Run `sql/test_activation_redemption.sql` on a scratch/staging database after applying the migration.

The script covers:

1. First redemption of a valid unused code succeeds.
2. Second redemption of the same code fails with `used`.
3. Two different users redeeming the same code results in one success.
4. Same user double-clicking with the same `request_id` returns the first result only.
5. Client retry after timeout with the same `request_id` does not extend subscription twice.
6. Expired activation code fails with `expired`.
7. Disabled activation code fails with `disabled`.
8. Unknown activation code fails with `invalid_code`.
9. If subscription update fails, the transaction rolls back and the activation code remains unused.
10. Case and whitespace variations normalize to the same code and cannot bypass the unique code rule.

True simultaneous redemption should be tested with two database sessions or API requests against the same unused code. Expected final state: exactly one success redemption and `activation_codes.status = 'used'`.

## Historical Audit

Run `sql/audit_activation_codes.sql` first. Do not delete historical rows automatically. For duplicated codes, review users, usage times, and added days, then disable affected codes while preserving redemption records for audit.
