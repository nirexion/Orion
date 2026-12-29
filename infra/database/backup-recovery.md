# Orion Database Backup & Recovery Runbook

> **Current Backend Storage Note:** By default, `/backend` runs with `InMemoryStorageAdapter` for fast local development and single-instance testing. **Before multi-instance production deployment**, wire a durable transactional adapter (Google Cloud Firestore Native mode or Redis/Postgres) so device pairings, revocations, replay caches, and operational audit metadata survive restarts.

> **Android App Posture:** The Android app (`com.nirexion.orion`) stores **no cloud user data** and requires **no login**. Local operational logs stay in an encrypted SQLCipher database excluded from cloud backups (`backup_rules.xml`, `data_extraction_rules.xml`).

---

## Automated Backup Strategy (Firestore Production Backend)

1. **Enable Point-in-Time Recovery (PITR):** 7-day rolling recovery window.
   ```bash
   gcloud firestore databases update \
     --project="$GCP_PROJECT_ID" \
     --database="(default)" \
     --enable-pitr
   ```

2. **Create a Daily Scheduled Export (Cost-Efficient Coldline Bucket):**
   ```bash
   gcloud firestore export "gs://${GCP_PROJECT_ID}-orion-backups/$(date +%Y-%m-%d)" \
     --project="$GCP_PROJECT_ID" \
     --async
   ```
   Configure a GCS lifecycle rule deleting exports older than **30 days** to control storage cost.

3. **Zero Conversation History Rule:** Backups contain only device registrations, public pairing/session metadata, revocation state, and operational audit metadata — **never** official AI assistant chat history or raw secrets.

## Recovery & Restore Procedure

1. Pause incoming traffic or deploy a maintenance revision if restoring corrupted state.
2. Restore to a new staging database first to verify integrity:
   ```bash
   gcloud firestore import "gs://${GCP_PROJECT_ID}-orion-backups/<YYYY-MM-DD>" \
     --project="$GCP_PROJECT_ID" \
     --database="(default)"
   ```
3. Verify:
   - `GET /health` returns `200 OK`
   - `GET /ready` returns `200 OK`
   - Revoked devices remain revoked (`POST /v1/devices/:id/revoke` state intact)
4. Rotate `JWT_SIGNING_SECRET` in Secret Manager if compromise is suspected — this immediately invalidates all active tokens across all instances.

## Quarterly Recovery Drill
- Restore the latest backup into the `dev` project once per quarter.
- Confirm RTO (Recovery Time Objective) `< 30 minutes` and RPO (Recovery Point Objective) `< 24 hours` (or `< 5 minutes` with PITR enabled).
