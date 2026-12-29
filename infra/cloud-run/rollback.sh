#!/usr/bin/env bash
set -euo pipefail

ENVIRONMENT="${1:-}"
REVISION="${2:-}"

if [[ "$ENVIRONMENT" != "dev" && "$ENVIRONMENT" != "prod" ]]; then
  echo "Usage: $0 <dev|prod> [REVISION_NAME]" >&2
  exit 1
fi

: "${GCP_PROJECT_ID:?GCP_PROJECT_ID is required}"
GCP_REGION="${GCP_REGION:-asia-southeast1}"
SERVICE_NAME="orion-mcp-backend-${ENVIRONMENT}"

if [[ -z "$REVISION" ]]; then
  echo "==> Listing recent revisions for ${SERVICE_NAME}:"
  gcloud run revisions list \
    --project="${GCP_PROJECT_ID}" \
    --region="${GCP_REGION}" \
    --service="${SERVICE_NAME}" \
    --limit=5
  echo
  echo "Re-run with a target revision: $0 ${ENVIRONMENT} <REVISION_NAME>"
  exit 0
fi

echo "==> Routing 100% traffic of ${SERVICE_NAME} to revision ${REVISION}"
gcloud run services update-traffic "${SERVICE_NAME}" \
  --project="${GCP_PROJECT_ID}" \
  --region="${GCP_REGION}" \
  --to-revisions="${REVISION}=100"

SERVICE_URL="$(gcloud run services describe "${SERVICE_NAME}" \
  --project="${GCP_PROJECT_ID}" \
  --region="${GCP_REGION}" \
  --format='value(status.url)')"

echo "==> Verifying health after rollback: ${SERVICE_URL}/health"
curl -fsS --max-time 10 "${SERVICE_URL}/health"
echo
echo "==> Rollback to ${REVISION} complete."
