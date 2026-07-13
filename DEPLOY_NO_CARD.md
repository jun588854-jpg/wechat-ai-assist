# No-Card Deployment: Supabase + Vercel

This path avoids Render billing setup.

- Database: Supabase Free PostgreSQL
- API hosting: Vercel Hobby
- Android app: calls the deployed Vercel API URL

Official pages:

- Vercel Pricing: https://vercel.com/pricing
- Supabase Pricing: https://supabase.com/pricing
- Vercel Node backends: https://vercel.com/docs/frameworks/backend/express

## 1. Create Supabase Project

1. Open https://supabase.com
2. Sign in with GitHub.
3. Create a new project.
4. Save the database password you set.
5. Wait until the project is ready.

## 2. Apply Database Migration

1. In Supabase, open your project.
2. Open SQL Editor.
3. Copy the full content of:

```text
server/migrations/001_activation_codes.sql
```

4. Paste into SQL Editor and run it.

This creates:

- `activation_codes`
- `user_subscriptions`
- `activation_redemptions`
- `redeem_activation_code(...)`

## 3. Get Supabase DATABASE_URL

In Supabase, open:

```text
Project Settings > Database > Connection string
```

Use the URI / direct connection string format. It usually looks like:

```text
postgresql://postgres.xxx:YOUR-PASSWORD@aws-xxx.pooler.supabase.com:6543/postgres
```

Replace `[YOUR-PASSWORD]` with your database password.

## 4. Deploy API on Vercel

1. Open https://vercel.com
2. Sign in with GitHub.
3. Click `Add New... > Project`.
4. Select GitHub repository:

```text
jun588854-jpg/wechat-ai-assist
```

5. Set `Root Directory` to:

```text
server
```

6. Add Environment Variable:

```text
DATABASE_URL=your_supabase_connection_string
```

7. Click Deploy.

## 5. Verify API

After deploy, Vercel gives a URL like:

```text
https://wechat-ai-assist-xxx.vercel.app
```

Open:

```text
https://wechat-ai-assist-xxx.vercel.app/health
```

Expected:

```json
{"ok":true}
```

## 6. Configure Android

Add the Vercel URL to Android `local.properties`:

```properties
ACTIVATION_API_BASE_URL=https://wechat-ai-assist-xxx.vercel.app
```

Then rebuild APK.

## 7. Create Activation Codes

Because Vercel functions are not an interactive shell, create codes directly in Supabase SQL Editor:

```sql
INSERT INTO activation_codes(code, status, duration_days, expires_at)
VALUES
  (normalize_activation_code('MONTH001'), 'unused', 30, NULL),
  (normalize_activation_code('QUARTER001'), 'unused', 90, NULL),
  (normalize_activation_code('HALF001'), 'unused', 180, NULL);
```

Use your own random codes. Keep them uppercase letters/numbers, 8 to 16 characters is easiest.

## 8. Audit

Run `server/sql/audit_activation_codes.sql` in Supabase SQL Editor to inspect duplicate or inconsistent historical redemption data.
