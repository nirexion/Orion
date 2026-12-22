import crypto from "node:crypto";
import http from "node:http";
import path from "node:path";
import { fileURLToPath } from "node:url";
import { ZodError } from "zod";
import { loadConfig } from "../config.js";
import { createPool } from "../db/pool.js";
import type { AdapterPipelineDeps } from "./canonical.js";
import { handleGeminiFunctionCalls } from "./geminiAdapter.js";
import { handleOpenAIToolCalls } from "./openaiAdapter.js";
import {
  toGeminiTools,
  toOpenAIChatTools,
  toOpenAIResponsesTools,
} from "./schemaExport.js";

const MAX_BODY_BYTES = 3 * 1024 * 1024; // 3 MiB (covers 2 MiB fs_write_file + JSON envelope)

export interface AdapterServerOptions {
  deps: AdapterPipelineDeps;
  authToken: string;
}

class HttpPayloadError extends Error {
  constructor(
    public readonly statusCode: number,
    message: string
  ) {
    super(message);
  }
}

function sendJson(
  res: http.ServerResponse,
  statusCode: number,
  body: unknown
): void {
  const payload = JSON.stringify(body, null, 2);
  res.writeHead(statusCode, {
    "Content-Type": "application/json; charset=utf-8",
    "Cache-Control": "no-store",
    "X-Content-Type-Options": "nosniff",
  });
  res.end(payload);
}

function verifyBearerToken(
  authHeader: string | undefined,
  expectedToken: string
): boolean {
  if (!authHeader || !expectedToken) {
    return false;
  }
  const match = /^Bearer\s+(.+)$/i.exec(authHeader.trim());
  if (!match || !match[1]) {
    return false;
  }
  const providedBuf = Buffer.from(match[1].trim(), "utf8");
  const expectedBuf = Buffer.from(expectedToken, "utf8");
  if (providedBuf.length !== expectedBuf.length) {
    return false;
  }
  return crypto.timingSafeEqual(providedBuf, expectedBuf);
}

async function readJsonBody(req: http.IncomingMessage): Promise<unknown> {
  const chunks: Buffer[] = [];
  let totalBytes = 0;

  for await (const chunk of req) {
    const buf = Buffer.isBuffer(chunk) ? chunk : Buffer.from(chunk);
    totalBytes += buf.length;
    if (totalBytes > MAX_BODY_BYTES) {
      throw new HttpPayloadError(
        413,
        `Request body exceeds ${MAX_BODY_BYTES}-byte limit.`
      );
    }
    chunks.push(buf);
  }

  const rawText = Buffer.concat(chunks).toString("utf8").trim();
  if (!rawText) {
    throw new HttpPayloadError(400, "Request body must not be empty.");
  }

  try {
    return JSON.parse(rawText);
  } catch {
    throw new HttpPayloadError(400, "Request body must be valid JSON.");
  }
}

function singleHeaderValue(value: string | string[] | undefined): string | undefined {
  if (Array.isArray(value)) {
    return value[0];
  }
  return value;
}

/**
 * Creates the local HTTP adapter server exposing OpenAI and Gemini tool schemas
 * and function-call endpoints backed by Orion's existing validation middleware.
 *
 * Protected routes require `Authorization: Bearer <ORION_ADAPTER_TOKEN>`.
 */
export function createAdapterHttpServer(options: AdapterServerOptions): http.Server {
  const { deps, authToken } = options;
  if (!authToken || authToken.trim().length < 16) {
    throw new Error(
      "ORION_ADAPTER_TOKEN must be set to a secret string of at least 16 characters."
    );
  }

  return http.createServer(async (req, res) => {
    try {
      const method = req.method ?? "GET";
      const parsedUrl = new URL(req.url ?? "/", "http://127.0.0.1");
      const pathname = parsedUrl.pathname;

      if (method === "GET" && pathname === "/health") {
        sendJson(res, 200, { status: "ok", service: "orion-mcp-adapter" });
        return;
      }

      // Every /v1/* route requires a valid Bearer token
      if (!verifyBearerToken(req.headers.authorization, authToken)) {
        sendJson(res, 401, {
          error: "unauthorized",
          message: "Missing or invalid Authorization: Bearer token.",
        });
        return;
      }

      if (method === "GET" && pathname === "/v1/tools/openai") {
        const format = parsedUrl.searchParams.get("format") === "responses"
          ? "responses"
          : "chat";
        sendJson(res, 200, {
          provider: "openai",
          format,
          tools: format === "responses" ? toOpenAIResponsesTools() : toOpenAIChatTools(),
        });
        return;
      }

      if (method === "GET" && pathname === "/v1/tools/gemini") {
        sendJson(res, 200, {
          provider: "gemini",
          tools: toGeminiTools(),
        });
        return;
      }

      const headerIdentity = {
        model: singleHeaderValue(req.headers["x-orion-model"]),
        sessionId: singleHeaderValue(req.headers["x-orion-session-id"]),
      };

      if (method === "POST" && pathname === "/v1/openai/tool-calls") {
        const body = await readJsonBody(req);
        const result = await handleOpenAIToolCalls(deps, body, headerIdentity);
        sendJson(res, 200, result);
        return;
      }

      if (method === "POST" && pathname === "/v1/gemini/function-calls") {
        const body = await readJsonBody(req);
        const result = await handleGeminiFunctionCalls(deps, body, headerIdentity);
        sendJson(res, 200, result);
        return;
      }

      sendJson(res, 404, { error: "not_found", message: `Unknown route: ${method} ${pathname}` });
    } catch (err) {
      if (err instanceof HttpPayloadError) {
        sendJson(res, err.statusCode, { error: "bad_request", message: err.message });
        return;
      }
      if (err instanceof ZodError) {
        sendJson(res, 400, {
          error: "invalid_request",
          message: "Adapter payload failed schema validation.",
          issues: err.issues.map((i) => `${i.path.join(".") || "(root)"}: ${i.message}`),
        });
        return;
      }
      const message = err instanceof Error ? err.message : String(err);
      if (
        message.includes("must include either") ||
        message.includes("No valid ")
      ) {
        sendJson(res, 400, { error: "invalid_request", message });
        return;
      }
      console.error("[orion-adapter] Request error:", err);
      sendJson(res, 500, { error: "internal_error", message: "Internal adapter error." });
    }
  });
}

async function main(): Promise<void> {
  const config = loadConfig();
  const authToken = (process.env.ORION_ADAPTER_TOKEN ?? "").trim();
  if (!authToken || authToken.length < 16) {
    throw new Error(
      "Missing or too-short ORION_ADAPTER_TOKEN (min 16 chars). Copy .env.example to .env and set a random token."
    );
  }

  const host = (process.env.ORION_ADAPTER_HOST ?? "127.0.0.1").trim() || "127.0.0.1";
  const parsedPort = Number.parseInt(process.env.ORION_ADAPTER_PORT ?? "8787", 10);
  const port = Number.isFinite(parsedPort) && parsedPort > 0 && parsedPort < 65536 ? parsedPort : 8787;

  const pool = createPool(config.databaseUrl);
  await pool.query("SELECT 1");

  const server = createAdapterHttpServer({
    deps: { db: pool, sandboxRoot: config.sandboxRoot },
    authToken,
  });

  server.listen(port, host, () => {
    console.error(`[orion-adapter] Connected to Postgres. Sandbox root: ${config.sandboxRoot}`);
    console.error(`[orion-adapter] Listening on http://${host}:${port}`);
    console.error("[orion-adapter] Routes: GET /v1/tools/openai, GET /v1/tools/gemini, POST /v1/openai/tool-calls, POST /v1/gemini/function-calls");
  });

  const shutdown = async () => {
    console.error("[orion-adapter] Shutting down...");
    server.close();
    await pool.end();
    process.exit(0);
  };
  process.on("SIGINT", shutdown);
  process.on("SIGTERM", shutdown);
}

const __filename = fileURLToPath(import.meta.url);
const isEntrypoint =
  process.argv[1] && path.resolve(process.argv[1]) === path.resolve(__filename);

if (isEntrypoint) {
  main().catch((err: unknown) => {
    console.error("[orion-adapter] Fatal startup error:", err);
    process.exit(1);
  });
}
