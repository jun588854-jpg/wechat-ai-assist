import "./load-env.js";
import fs from "node:fs/promises";
import path from "node:path";
import { fileURLToPath } from "node:url";
import pg from "pg";

const { Pool } = pg;
const __dirname = path.dirname(fileURLToPath(import.meta.url));
const pool = new Pool({ connectionString: process.env.DATABASE_URL });

async function runSql(relativePath) {
  if (!process.env.DATABASE_URL) {
    throw new Error("DATABASE_URL is required");
  }
  const filePath = path.resolve(__dirname, "..", relativePath);
  const sql = await fs.readFile(filePath, "utf8");
  await pool.query(sql);
  console.log(`Executed ${relativePath}`);
}

try {
  const target = process.argv[2];
  if (!target) {
    throw new Error("Usage: node src/run-sql.js <relative-sql-path>");
  }
  await runSql(target);
} finally {
  await pool.end();
}

