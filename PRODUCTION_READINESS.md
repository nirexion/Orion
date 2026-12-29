# Orion Production Readiness Checklist

Statuses reflect what is **verified in this workspace** (`[x]`) versus **requiring live GCP / Play Store / physical-device setup** (`[ ]`).

**Related Documentation:** [`MCP_CONFIGURATION_GUIDE.md`](MCP_CONFIGURATION_GUIDE.md) · [`USER_GUIDE.md`](USER_GUIDE.md) · [`DEVELOPER_DOCS.md`](DEVELOPER_DOCS.md) · [`TEST_REPORT.md`](TEST_REPORT.md) · [`KNOWN_LIMITATIONS.md`](KNOWN_LIMITATIONS.md) · [`DEPLOYMENT.md`](DEPLOYMENT.md)

## 1. Repository & Secrets Hygiene
- [x] Android (`app/`), backend (`backend/`), shared contracts (`contracts/`), edge gateway (`orion-cloud-gateway/`), and infrastructure (`infra/`) are clearly separated.
- [x] Development and production environment templates exist (`infra/environments/dev.env.example`, `infra/environments/prod.env.example`).
- [x] `.gitignore` excludes `.env`, keystores (`*.jks`, `*.keystore`), private keys, service accounts, `node_modules/`, and build artifacts.
- [x] `README.md`, `MCP_CONFIGURATION_GUIDE.md`, `USER_GUIDE.md`, `DEVELOPER_DOCS.md`, `TEST_REPORT.md`, and `KNOWN_LIMITATIONS.md` document architecture, setup, test results, and boundaries.
- [x] Zero hardcoded API keys or private secrets in source code.

## 2. CI/CD & Security Scanning
- [x] Backend CI (`.github/workflows/backend-ci.yml`) runs `npm ci`, TypeScript typecheck, build, unit/MCP/security/observability tests, `npm audit`, gateway checks, Docker build verification, and infra validation.
- [x] Security scanning workflow (`.github/workflows/security-scan.yml`) blocks tracked secret/keystore files and runs weekly `npm audit`.
- [x] Android CI (`.github/workflows/android-build.yml`) runs unit/Robolectric tests, builds signed debug/release APKs and release AAB, verifies `zipalign` + `apksigner`, and publishes SHA-256 checksums.
- [x] Cloud Run deployment workflow (`.github/workflows/deploy-cloud-run.yml`) uses Workload Identity Federation with `dev`/`prod` environment separation.
- [ ] Enable GitHub branch protection rules on `main` requiring all CI checks to pass before merge.

## 3. Backend Deployment (Cloud Run)
- [x] Hardened multi-stage `backend/Dockerfile` (`node:22-alpine`, `npm ci --omit=dev`, non-root `USER node`, `HEALTHCHECK`).
- [x] `backend/.dockerignore` keeps tests, secrets, and local caches out of images.
- [x] Cloud Run specs (`service.dev.yaml`, `service.prod.yaml`) and parameterized `deploy.sh` / `rollback.sh` scripts created.
- [x] Startup (`/health`) and draining readiness/liveness (`/ready`) probes wired.
- [ ] Provision GCP project, Artifact Registry repository, Secret Manager secrets (`orion-jwt-signing-secret-prod`, `orion-metrics-token-prod`), and Workload Identity Federation.
- [ ] Map production custom domain (`orion.nirexion.dev`) with managed TLS certificate and verify HTTPS/WSS end-to-end.
- [ ] Replace default `InMemoryStorageAdapter` with a durable transactional Firestore/database adapter before scaling beyond 1 instance.

## 4. Android Release
- [x] Release signing consumes environment variables (`KEYSTORE_PATH`, `STORE_PASSWORD`, `KEY_PASSWORD`) — never hardcoded.
- [x] Version bump script (`infra/android/bump-version.sh`) and release notes template (`infra/android/release-notes-template.md`) created.
- [x] CI produces installable APK and Play Store AAB artifacts with SHA-256 checksums.
- [x] Rollback strategy documented for both Play Console and GitHub Releases.
- [ ] Upload production keystore (`UPLOAD_KEYSTORE_BASE64`, `STORE_PASSWORD`, `KEY_PASSWORD`) to GitHub Secrets and complete a signed release smoke test on a physical Android device.

## 5. Monitoring & Alerting
- [x] Lightweight Prometheus-compatible `MetricsCollector` exposes `/metrics` (auth-gated via `METRICS_BEARER_TOKEN` or loopback-only).
- [x] Tracks HTTP counts, 5xx errors, rolling avg/p95 latency, MCP failures, command errors, security events, active WebSocket connections/sessions, and shutdown drain state.
- [x] Google Cloud Monitoring dashboard (`infra/monitoring/dashboard.json`) and alert policies (`infra/monitoring/alerts.json`) created.
- [ ] Import dashboard & alert policies into GCP Cloud Monitoring and bind notification channels (email/PagerDuty/Slack).

## 6. Reliability & Recovery
- [x] Device reconnection handling ignores stale disconnect callbacks (`DeviceSessionService`).
- [x] Command timeout handling returns `504 COMMAND_TIMEOUT`.
- [x] Duplicate/replay command protection enforced with nonces and timestamp windows.
- [x] Graceful `SIGTERM`/`SIGINT` shutdown flips `/ready` to `503 draining` with bounded exit timer.
- [x] Backup, PITR, and disaster recovery runbook documented (`infra/database/backup-recovery.md`).
- [ ] Enable Firestore PITR + daily scheduled exports and run the first quarterly restore drill once the persistent DB adapter is live.

## 7. Cost Control
- [x] Scale-to-zero (`minScale: 0`), CPU throttling, hard `maxScale` caps, and request concurrency (`80`) configured for dev and prod.
- [x] Artifact Registry cleanup policy (`infra/cost-control/artifact-cleanup-policy.json`) created.
- [x] Cost sizing and budget alert commands documented (`infra/cost-control/budget-and-sizing.md`).
- [ ] Apply billing budget alerts (`$25/mo` default) and Artifact Registry cleanup policy in the live GCP project.
