import dotenv from "dotenv";
import fs from "node:fs";
import path from "node:path";

dotenv.config();

export interface OrionConfig {
  databaseUrl: string;
  sandboxRoot: string;
}

/**
 * Loads and validates runtime configuration from environment variables.
 * Resolves ORION_SANDBOX_ROOT to its canonical real path (creating it if missing)
 * so every downstream path check compares against a stable, symlink-free root.
 */
export function loadConfig(): OrionConfig {
  const databaseUrl = (process.env.DATABASE_URL ?? "").trim();
  if (!databaseUrl) {
    throw new Error(
      "Missing DATABASE_URL environment variable. Copy .env.example to .env and set DATABASE_URL."
    );
  }

  const rawRoot = (process.env.ORION_SANDBOX_ROOT ?? "").trim();
  if (!rawRoot) {
    throw new Error(
      "Missing ORION_SANDBOX_ROOT environment variable. Copy .env.example to .env and set an absolute sandbox directory path."
    );
  }

  const resolved = path.resolve(rawRoot);
  fs.mkdirSync(resolved, { recursive: true });
  const realRoot = fs.realpathSync(resolved);

  return {
    databaseUrl,
    sandboxRoot: realRoot,
  };
}
