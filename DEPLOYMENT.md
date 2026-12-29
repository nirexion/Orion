# Orion Deployment & Operations Guide

This guide covers deploying Orion’s containerized MCP backend to **Google Cloud Run**, managing secrets and HTTPS, releasing signed Android APK/AAB artifacts, monitoring health and security events, handling rollbacks, and controlling hosting costs.

---

## 1. Environments

| Environment | Cloud Run Service | Config Template | Min / Max Instances | Rate Limits (API / Auth) |
| :--- | :--- | :--- | :--- | :--- |
| **Development** | `orion-mcp-backend-dev` | `infra/environments/dev.env.example` | `0 / 2` | `120 / 40` per min |
| **Production** | `orion-mcp-backend-prod` | `infra/environments/prod.env.example` | `0 / 10` | `60 / 20` per min |

Never commit `.env`, `*.jks`, `*.keystore`, `*.pem`, `*.key`, or service account JSON files. `.gitignore` and `.github/workflows/security-scan.yml` enforce this policy.

---

## 2. Backend Deployment (Google Cloud Run)

### One-Time GCP Setup
1. Enable required APIs:
   ```bash
   gcloud services enable run.googleapis.com artifactregistry.googleapis.com \
     secretmanager.googleapis.com monitoring.googleapis.com \
     --project="$GCP_PROJECT_ID"
   ```
2. Create the Artifact Registry Docker repository and apply cost-saving cleanup rules:
   ```bash
   gcloud artifacts repositories create orion \
     --project="$GCP_PROJECT_ID" \
     --location="asia-southeast1" \
     --repository-format=docker

   gcloud artifacts repositories set-cleanup-policies orion \
     --project="$GCP_PROJECT_ID" \
     --location="asia-southeast1" \
     --policy=infra/cost-control/artifact-cleanup-policy.json
   ```
3. Store required secrets in **Google Secret Manager** (repeat for `-dev` and `-prod`):
   ```bash
   openssl rand -base64 48 | tr -d '\n' | gcloud secrets create orion-jwt-signing-secret-prod \
     --project="$GCP_PROJECT_ID" --data-file=-

   openssl rand -base64 32 | tr -d '\n' | gcloud secrets create orion-metrics-token-prod \
     --project="$GCP_PROJECT_ID" --data-file=-
   ```
4. Create least-privilege runtime service accounts (`orion-backend-dev`, `orion-backend-prod`) with `roles/secretmanager.secretAccessor` only on their environment's secrets.
5. Configure **Workload Identity Federation** for GitHub Actions and set these per-environment variables/secrets in GitHub:
   - Variables: `GCP_PROJECT_ID`, `GCP_REGION`, `GCP_ARTIFACT_REPO`, `PUBLIC_BASE_URL`, `ALLOWED_CORS_ORIGINS`, `FIREBASE_PROJECT_ID`
   - Secrets: `GCP_WORKLOAD_IDENTITY_PROVIDER`, `GCP_DEPLOY_SERVICE_ACCOUNT`

### Deploy via GitHub Actions or CLI
- **GitHub Actions:** Run `.github/workflows/deploy-cloud-run.yml` (`workflow_dispatch`) selecting `dev` or `prod`.
- **CLI:**
  ```bash
  export GCP_PROJECT_ID="your-project-id"
  export PUBLIC_BASE_URL="https://orion.nirexion.dev"
  ./infra/cloud-run/deploy.sh prod
  ```

### HTTPS & Custom Domain
- Cloud Run enforces managed HTTPS/TLS automatically at the edge (leave `TLS_CERT_PATH` and `TLS_KEY_PATH` empty).
- Map your custom domain (`orion.nirexion.dev`) via Cloud Run Domain Mappings or an External HTTPS Load Balancer and point DNS `CNAME`/`A` records as instructed by GCP.

### Health Checks & Graceful Shutdown
- **Startup probe:** `GET /health` (returns `status`, `version`, `environment`, `uptimeSec`, `storageDriver`).
- **Readiness/Liveness probe:** `GET /ready` (returns `200 ready` normally, `503 draining` immediately on `SIGTERM`/`SIGINT` while closing active sessions and sockets cleanly with a 10-second exit guard).
- **Container healthcheck:** Configured inside `backend/Dockerfile`.

### Rollback Backend
```bash
# List last 5 revisions
./infra/cloud-run/rollback.sh prod

# Route 100% traffic back to a known-good revision
./infra/cloud-run/rollback.sh prod orion-mcp-backend-prod-00001-abc
```

---

## 3. Database Access, Backup & Recovery
- Current default backend storage is `InMemoryStorageAdapter` (single-instance dev/test).
- Before scaling production beyond 1 instance, attach a transactional Firestore/database adapter using the least-privilege service account and follow [infra/database/backup-recovery.md](infra/database/backup-recovery.md) for PITR, daily exports, and quarterly restore drills.
- Android app data remains strictly on-device in SQLCipher with zero cloud user data.

---

## 4. Android Release (Signed APK & AAB)

### Configure Signing Securely
Add these repository secrets in GitHub Actions (never commit keystores):
- `UPLOAD_KEYSTORE_BASE64` — base64-encoded upload keystore (`my-upload-key.jks`)
- `STORE_PASSWORD`
- `KEY_PASSWORD`

For local release builds, export variables matching `infra/android/signing.env.example` in your shell.

### Version Bump & Build
```bash
# Bump versionCode & versionName safely (leaves signingConfigs untouched)
./infra/android/bump-version.sh 2 1.1.0

# Test and build signed APK + Google Play AAB
./gradlew :app:testDebugUnitTest :app:assembleRelease :app:bundleRelease
```

CI (`.github/workflows/android-build.yml`) automatically verifies APK zip integrity, `zipalign`, `apksigner`, generates SHA-256 checksums, uploads `Orion-debug.apk`, `Orion-release.apk`, and `Orion-release.aab`, and publishes GitHub Releases with generated notes based on `infra/android/release-notes-template.md`.

### Android Rollback Strategy
1. Pause staged rollout immediately in Google Play Console.
2. Promote the previous verified AAB/APK release (or move GitHub Releases `latest` tag back to the previous release tag).
3. Because Android never forces destructive migrations on local logs, users stay protected; if an issue originates from the cloud gateway, roll back Cloud Run first.

---

## 5. Monitoring, Alerts & Reliability

- **Prometheus Metrics:** `GET /metrics` exposes HTTP counts, 5xx errors, rolling avg/p95 latency, MCP connection failures, command execution errors, security event counts (401/403/429), active WebSocket connections/sessions, draining state, and memory RSS. Protected by `METRICS_BEARER_TOKEN` (constant-time check; loopback-only when unset).
- **Cloud Monitoring:** Import `infra/monitoring/dashboard.json` and `infra/monitoring/alerts.json` to alert on:
  - 5xx error spikes
  - p95 latency > 2000ms
  - 4xx auth/security event spikes
  - `/health` uptime probe failures
- **Built-in Reliability Controls:**
  - WebSocket reconnect tracking ignoring stale socket close events (`DeviceSessionService`)
  - Bounded command timeouts returning `504 COMMAND_TIMEOUT`
  - Duplicate/replay protection via nonce + timestamp window checks (`ReplayProtector`)
  - Graceful `SIGTERM`/`SIGINT` draining (`503` on `/ready`)

---

## 6. Cost Control
See [infra/cost-control/budget-and-sizing.md](infra/cost-control/budget-and-sizing.md) for scale-to-zero defaults, Artifact Registry cleanup automation, log retention limits, and billing budget alerts.
