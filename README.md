# Orion by Nirexion — AI Device Automation Platform (MCP)

**Orion** (`com.nirexion.orion`) is a native Android MCP device automation platform and cloud relay gateway. Compatible external AI assistants (**ChatGPT**, **Gemini**, **Claude**, and other MCP clients) discover and invoke authorized Android device tools over **Streamable HTTP** and **OAuth 2.1**.

> **Privacy-first architecture:** Orion is strictly a device capability provider — **not** an independent chatbot. The Android app requires **no login**, embeds **no LLM or API keys**, and stores **no cloud user data or conversation history**.

---

## Repository Structure

| Module | Path | Responsibility |
| :--- | :--- | :--- |
| **Android App** | `app/` | Kotlin + Jetpack Compose frontend (`Onboarding`, `Home`, `AI Connections`, `Device Control`, `Activity`, `Security Center`, `Settings`), Device Execution Engine, and on-device MCP server. |
| **Cloud Backend** | `backend/` | Node.js 22 + TypeScript MCP server, OAuth 2.1 service, outbound device WebSocket relay, command router, security controls, audit metadata store, and Prometheus `/metrics`. |
| **Edge Gateway** | `orion-cloud-gateway/` | Optional lightweight Cloudflare Workers / Node.js public HTTPS/WSS edge relay alternative. |
| **Shared Contracts** | `contracts/` | Canonical tool schemas, risk tiers (`T0`/`T1`/`T2`), and protocol limits. |
| **Infrastructure** | `infra/` | Separated `dev`/`prod` env templates, Cloud Run manifests & deploy/rollback scripts, monitoring dashboards/alerts, Android release tooling, backup/recovery runbook, and cost controls. |
| **CI/CD** | `.github/workflows/` | Automated Android APK/AAB builds, backend CI + Docker build, security/secret scanning, and Cloud Run/edge deployments. |

---

## Environment Templates (Never Commit Secrets)

- Android root: `.env.example`
- Backend local: `backend/.env.example`
- Dev environment: `infra/environments/dev.env.example`
- Prod environment: `infra/environments/prod.env.example`
- Android signing template: `infra/android/signing.env.example`

Copy templates locally into ignored `.env` files. In CI/CD and Cloud Run, inject real secrets via **GitHub Actions Secrets** and **Google Secret Manager**.

---

## Quick Start

### Backend (Node.js 22 + TypeScript)
```bash
cp infra/environments/dev.env.example backend/.env
npm --prefix backend ci
npm --prefix backend run typecheck
npm --prefix backend run build
npm --prefix backend test
npm --prefix backend start
```

### Android (JDK 21 + Android SDK 36)
```bash
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleDebug
./gradlew :app:assembleRelease
./gradlew :app:bundleRelease
```

---

## Documentation

- [DEPLOYMENT.md](DEPLOYMENT.md) — End-to-end Cloud Run, HTTPS, secrets, database, Android release, monitoring & rollback guide.
- [PRODUCTION_READINESS.md](PRODUCTION_READINESS.md) — Pre-launch production readiness checklist.
- [SECURITY_AUDIT_REPORT.md](SECURITY_AUDIT_REPORT.md) — Security audit findings, verified protections, and unresolved risks.
- [infra/cost-control/budget-and-sizing.md](infra/cost-control/budget-and-sizing.md) — Scale-to-zero sizing, budgets, and cleanup policies.
- [infra/database/backup-recovery.md](infra/database/backup-recovery.md) — Backup, PITR, and disaster recovery runbook.
