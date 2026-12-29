import assert from "node:assert/strict";
import test from "node:test";
import { createOrionServer } from "../dist/server.js";

async function startServer() {
  const app = createOrionServer({
    heartbeatSweepMs: 0,
    config: {
      publicBaseUrl: "http://127.0.0.1",
      allowedCorsOrigins: ["http://127.0.0.1"],
      jwtSigningSecret: "ops-test-secret-0123456789abcdef-0123456789",
    },
  });
  await new Promise((resolve) => app.server.listen(0, "127.0.0.1", resolve));
  const addr = app.server.address();
  const port = typeof addr === "object" && addr ? addr.port : 0;
  return { app, baseUrl: `http://127.0.0.1:${port}` };
}

test("Observability: /health, /ready draining transition, and /metrics Prometheus exposition", async () => {
  const prevToken = process.env.METRICS_BEARER_TOKEN;
  process.env.METRICS_BEARER_TOKEN = "ops-metrics-secret-token";
  const { app, baseUrl } = await startServer();
  try {
    const healthRes = await fetch(`${baseUrl}/health`);
    assert.equal(healthRes.status, 200);
    const health = await healthRes.json();
    assert.equal(health.status, "ok");
    assert.equal(typeof health.uptimeSec, "number");
    assert.equal(typeof health.environment, "string");

    const readyOk = await fetch(`${baseUrl}/ready`);
    assert.equal(readyOk.status, 200);
    assert.equal((await readyOk.json()).status, "ready");

    // Unauthenticated /metrics request must fail when METRICS_BEARER_TOKEN is configured
    const unauthMetrics = await fetch(`${baseUrl}/metrics`);
    assert.equal(unauthMetrics.status, 401);

    // Authenticated /metrics returns Prometheus metrics reflecting traffic & security event counter
    const metricsRes = await fetch(`${baseUrl}/metrics`, {
      headers: { authorization: "Bearer ops-metrics-secret-token" },
    });
    assert.equal(metricsRes.status, 200);
    const text = await metricsRes.text();
    assert.ok(text.includes("orion_http_requests_total"));
    assert.ok(text.includes("orion_http_latency_p95_ms"));
    assert.ok(text.includes("orion_security_events_total 1"));
    assert.ok(text.includes("orion_active_device_sockets 0"));
    assert.ok(text.includes("orion_shutting_down 0"));

    // Graceful shutdown marks /ready as 503 draining immediately
    app.beginShutdown();
    const readyDraining = await fetch(`${baseUrl}/ready`);
    assert.equal(readyDraining.status, 503);
    assert.equal((await readyDraining.json()).status, "draining");
  } finally {
    if (prevToken === undefined) delete process.env.METRICS_BEARER_TOKEN;
    else process.env.METRICS_BEARER_TOKEN = prevToken;
    await app.close();
  }
});
