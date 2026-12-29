/**
 * Lightweight, dependency-free observability metrics collector for Orion Cloud Backend.
 * Tracks HTTP traffic, latency percentiles, MCP connection failures, command errors,
 * security events, and live device connectivity without storing user content or secrets.
 */
export class MetricsCollector {
  private readonly startedAtMs = Date.now();
  private httpRequestsTotal = 0;
  private httpErrorsTotal = 0;
  private mcpFailuresTotal = 0;
  private commandErrorsTotal = 0;
  private securityEventsTotal = 0;
  private readonly recentLatenciesMs: number[] = [];
  private readonly maxLatencySamples = 500;

  recordHttpRequest(statusCode: number, durationMs: number): void {
    this.httpRequestsTotal += 1;
    if (statusCode >= 500) {
      this.httpErrorsTotal += 1;
    }
    if (Number.isFinite(durationMs) && durationMs >= 0) {
      if (this.recentLatenciesMs.length >= this.maxLatencySamples) {
        this.recentLatenciesMs.shift();
      }
      this.recentLatenciesMs.push(durationMs);
    }
  }

  recordMcpFailure(): void {
    this.mcpFailuresTotal += 1;
  }

  recordCommandError(): void {
    this.commandErrorsTotal += 1;
  }

  recordSecurityEvent(): void {
    this.securityEventsTotal += 1;
  }

  snapshot(gauges: { activeSockets: number; activeSessions: number; shuttingDown: boolean }) {
    const sorted = [...this.recentLatenciesMs].sort((a, b) => a - b);
    const avgLatencyMs =
      sorted.length === 0 ? 0 : Math.round((sorted.reduce((sum, n) => sum + n, 0) / sorted.length) * 100) / 100;
    const p95Index = sorted.length === 0 ? 0 : Math.min(sorted.length - 1, Math.floor(sorted.length * 0.95));
    const p95LatencyMs = sorted.length === 0 ? 0 : Math.round((sorted[p95Index] ?? 0) * 100) / 100;

    return {
      uptimeSec: Math.floor((Date.now() - this.startedAtMs) / 1000),
      httpRequestsTotal: this.httpRequestsTotal,
      httpErrorsTotal: this.httpErrorsTotal,
      mcpFailuresTotal: this.mcpFailuresTotal,
      commandErrorsTotal: this.commandErrorsTotal,
      securityEventsTotal: this.securityEventsTotal,
      avgLatencyMs,
      p95LatencyMs,
      activeSockets: gauges.activeSockets,
      activeSessions: gauges.activeSessions,
      shuttingDown: gauges.shuttingDown,
      memoryRssBytes: process.memoryUsage().rss,
    };
  }

  toPrometheusText(gauges: { activeSockets: number; activeSessions: number; shuttingDown: boolean }): string {
    const s = this.snapshot(gauges);
    return [
      "# HELP orion_uptime_seconds Process uptime in seconds.",
      "# TYPE orion_uptime_seconds gauge",
      `orion_uptime_seconds ${s.uptimeSec}`,
      "# HELP orion_http_requests_total Total HTTP requests handled.",
      "# TYPE orion_http_requests_total counter",
      `orion_http_requests_total ${s.httpRequestsTotal}`,
      "# HELP orion_http_errors_total Total HTTP 5xx server errors.",
      "# TYPE orion_http_errors_total counter",
      `orion_http_errors_total ${s.httpErrorsTotal}`,
      "# HELP orion_http_latency_avg_ms Rolling average HTTP latency in milliseconds.",
      "# TYPE orion_http_latency_avg_ms gauge",
      `orion_http_latency_avg_ms ${s.avgLatencyMs}`,
      "# HELP orion_http_latency_p95_ms Rolling p95 HTTP latency in milliseconds.",
      "# TYPE orion_http_latency_p95_ms gauge",
      `orion_http_latency_p95_ms ${s.p95LatencyMs}`,
      "# HELP orion_mcp_failures_total Total MCP transport or authentication failures.",
      "# TYPE orion_mcp_failures_total counter",
      `orion_mcp_failures_total ${s.mcpFailuresTotal}`,
      "# HELP orion_command_errors_total Total command execution or timeout errors.",
      "# TYPE orion_command_errors_total counter",
      `orion_command_errors_total ${s.commandErrorsTotal}`,
      "# HELP orion_security_events_total Total blocked security events (rate limit, replay, auth failure).",
      "# TYPE orion_security_events_total counter",
      `orion_security_events_total ${s.securityEventsTotal}`,
      "# HELP orion_active_device_sockets Currently open outbound Android WebSocket connections.",
      "# TYPE orion_active_device_sockets gauge",
      `orion_active_device_sockets ${s.activeSockets}`,
      "# HELP orion_active_device_sessions Currently active registered device sessions.",
      "# TYPE orion_active_device_sessions gauge",
      `orion_active_device_sessions ${s.activeSessions}`,
      "# HELP orion_shutting_down Whether the backend is draining for graceful shutdown.",
      "# TYPE orion_shutting_down gauge",
      `orion_shutting_down ${s.shuttingDown ? 1 : 0}`,
      "# HELP orion_memory_rss_bytes Resident set size memory usage in bytes.",
      "# TYPE orion_memory_rss_bytes gauge",
      `orion_memory_rss_bytes ${s.memoryRssBytes}`,
      "",
    ].join("\n");
  }
}
