import "./load-env.js";
import crypto from "node:crypto";
import pg from "pg";

const { Pool } = pg;
const pool = new Pool({ connectionString: process.env.DATABASE_URL });

function normalizeCode(value) {
  return String(value || "").trim().toUpperCase().replace(/[\s-]+/g, "");
}

function randomCode() {
  return crypto.randomBytes(6).toString("base64url").replace(/[^A-Z0-9]/gi, "").toUpperCase().slice(0, 10);
}

const durationDays = Number(process.argv[2] || 30);
const count = Number(process.argv[3] || 1);
const expiresAt = process.argv[4] || null;

if (!Number.isInteger(durationDays) || durationDays <= 0) {
  console.error("Usage: npm run create-code -- <duration_days> [count] [expires_at_iso]");
  process.exit(1);
}

try {
  for (let i = 0; i < count; i += 1) {
    let code = normalizeCode(randomCode());
    while (code.length < 8) code += randomCode();
    code = code.slice(0, 10);
    await pool.query(
      "INSERT INTO activation_codes(code, status, duration_days, expires_at) VALUES ($1, 'unused', $2, $3)",
      [code, durationDays, expiresAt]
    );
    console.log(code);
  }
} finally {
  await pool.end();
}

