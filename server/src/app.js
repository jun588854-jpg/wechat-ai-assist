import "./load-env.js";
import express from "express";
import pg from "pg";

const { Pool } = pg;
const app = express();
const pool = new Pool({
  connectionString: process.env.DATABASE_URL,
  ssl: process.env.DATABASE_URL ? { rejectUnauthorized: false } : undefined
});
const rateLimitBuckets = new Map();

app.use(express.json({ limit: "16kb" }));

function normalizeCode(value) {
  return String(value || "").trim().toUpperCase().replace(/[\s-]+/g, "");
}

function publicMessage(resultCode) {
  switch (resultCode) {
    case "success": return "兑换成功";
    case "used": return "激活码已使用";
    case "expired": return "激活码已过期";
    case "disabled": return "激活码已停用";
    case "rate_limited": return "请求过于频繁，请稍后再试";
    default: return "激活码无效";
  }
}

function clientKey(req, body) {
  return body.install_id || body.device_id || req.ip || "unknown";
}

function isRateLimited(key) {
  const now = Date.now();
  const windowMs = 60_000;
  const maxAttempts = 8;
  const current = rateLimitBuckets.get(key);
  if (!current || now - current.startedAt > windowMs) {
    rateLimitBuckets.set(key, { startedAt: now, attempts: 1 });
    return false;
  }
  current.attempts += 1;
  return current.attempts > maxAttempts;
}

app.get("/health", (_req, res) => {
  res.json({ ok: true });
});

app.post("/api/activation/redeem", async (req, res) => {
  const body = req.body || {};
  const code = normalizeCode(body.code);
  const requestId = String(body.request_id || "").trim();
  const userId = String(body.user_id || body.install_id || "").trim();
  const deviceId = String(body.device_id || "").trim();
  const installId = String(body.install_id || "").trim();

  if (!requestId || !userId || !code) {
    return res.status(400).json({ ok: false, result_code: "invalid_code", message: publicMessage("invalid_code") });
  }

  if (!process.env.DATABASE_URL) {
    return res.status(500).json({ ok: false, result_code: "server_error", message: "兑换服务未配置" });
  }

  if (isRateLimited(clientKey(req, body))) {
    return res.status(429).json({ ok: false, result_code: "rate_limited", message: publicMessage("rate_limited") });
  }

  try {
    const result = await pool.query(
      "SELECT ok, result_code, message, subscription_expire_at FROM redeem_activation_code($1, $2, $3, $4, $5)",
      [code, userId, deviceId, installId, requestId]
    );
    const row = result.rows[0];
    const status = row.ok ? 200 : row.result_code === "expired" ? 410 : row.result_code === "used" ? 409 : 400;
    return res.status(status).json({
      ok: row.ok,
      result_code: row.result_code,
      message: row.message || publicMessage(row.result_code),
      subscription_expire_at: row.subscription_expire_at || null
    });
  } catch (error) {
    console.error("activation redemption failed", error);
    const detail = process.env.NODE_ENV === "production" ? undefined : error.message;
    return res.status(500).json({
      ok: false,
      result_code: "server_error",
      message: "兑换失败，请稍后再试",
      error_code: error.code || "unknown_error",
      error_type: error.name || "Error",
      detail
    });
  }
});

export default app;


