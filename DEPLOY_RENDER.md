# Render Deployment Guide

I chose Render for the activation service because it can deploy the Node server and create a PostgreSQL database from `render.yaml` in one flow.

Official docs used:

- Render Node Express deploy: https://render.com/docs/deploy-node-express-app
- Render Blueprint reference: https://render.com/docs/blueprint-spec

## What is already prepared

- `render.yaml` at the project root
- Node service in `server/`
- PostgreSQL migration in `server/migrations/001_activation_codes.sql`
- Pre-deploy migration command: `npm run migrate`
- Health check: `/health`
- Database connection injected as `DATABASE_URL`

## Deploy Steps

1. Put this project on GitHub. Keep `.gitignore` as-is so `local.properties`, `server/.env`, and `server/node_modules` are not uploaded.
2. Open Render Dashboard: https://dashboard.render.com
3. Choose New > Blueprint.
4. Connect the GitHub repository containing this project.
5. Render will read `render.yaml`, create:
   - Web Service: `wechat-ai-assist-activation`
   - PostgreSQL database: `wechat-ai-assist-db`
6. Wait for deploy to finish.
7. Open the service URL and check:

```text
https://YOUR-SERVICE.onrender.com/health
```

Expected response:

```json
{"ok":true}
```

## Android Configuration After Deploy

After Render gives you the service URL, add this to Android `local.properties`:

```properties
ACTIVATION_API_BASE_URL=https://YOUR-SERVICE.onrender.com
```

Then rebuild the APK:

```powershell
$env:JAVA_HOME='C:\Program Files\Android\Android Studio\jbr'
$env:PATH="$env:JAVA_HOME\bin;$env:PATH"
.\gradlew.bat :app:assembleDebug
```

## Create Activation Codes

In Render Dashboard, open the web service Shell and run:

```bash
npm run create-code -- 30 10
npm run create-code -- 90 10
npm run create-code -- 180 10
```

Arguments:

```text
npm run create-code -- <duration_days> [count] [expires_at_iso]
```

Examples:

```bash
npm run create-code -- 30 20
npm run create-code -- 90 20
npm run create-code -- 180 20 2026-12-31T15:59:59Z
```

## Audit Historical Data

Run this in the Render service Shell:

```bash
npm run audit
```

This prints duplicate-use and inconsistent-state checks. It does not delete data.

## Database Test

Run this in a staging database first:

```bash
npm run test:db
```

The test script uses a transaction and rolls back its test data.

## Important

Do not put database credentials into the Android app. The Android app only gets `ACTIVATION_API_BASE_URL`. Only the server has `DATABASE_URL`.
