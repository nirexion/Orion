#!/usr/bin/env bash
set -euo pipefail

ENVIRONMENT="${1:-}"
if [[ "$ENVIRONMENT" != "dev" && "$ENVIRONMENT" != "prod" ]]; then
  echo "Usage: $0 <dev|prod>" >&2
  exit 1
fi

: "${GCP_PROJECT_ID:?GCP_PROJECT_ID is required}"
GCP_REGION="${GCP_REGION:-asia-southeast1}"
ARTIFACT_REPO="${ARTIFACT_REPO:-orion}"
IMAGE_TAG="${IMAGE_TAG:-$(git rev-parse --short HEAD)}"
SERVICE_NAME="orion-mcp-backend-${ENVIRONMENT}"
IMAGE_URI="${GCP_REGION}-docker.pkg.dev/${GCP_PROJECT_ID}/${ARTIFACT_REPO}/${SERVICE_NAME}:${IMAGE_TAG}"
PUBLIC_BASE_URL="${PUBLIC_BASE_URL:-https://orion.nirexion.dev}"
ALLOWED_CORS_ORIGINS="${ALLOWED_CORS_ORIGINS:-$PUBLIC_BASE_URL}"
FIREBASE_PROJECT_ID="${FIREBASE_PROJECT_ID:-}"

if [[ "$ENVIRONMENT" == "prod" ]]; then
  if [[ "$PUBLIC_BASE_URL" != https://* ]]; then
    echo "Error: PUBLIC_BASE_URL must use https:// in production." >&2
    exit 1
  fi
  NODE_ENV_VALUE="production"
  MIN_INSTANCES="${MIN_INSTANCES:-0}"
  MAX_INSTANCES="${MAX_INSTANCES:-10}"
  RATE_LIMIT="60"
  AUTH_RATE_LIMIT="20"
  JWT_SECRET_NAME="orion-jwt-signing-secret-prod"
  METRICS_SECRET_NAME="orion-metrics-token-prod"
  SA_EMAIL="orion-backend-prod@${GCP_PROJECT_ID}.iam.gserviceaccount.com"
else
  NODE_ENV_VALUE="development"
  MIN_INSTANCES="${MIN_INSTANCES:-0}"
  MAX_INSTANCES="${MAX_INSTANCES:-2}"
  RATE_LIMIT="120"
  AUTH_RATE_LIMIT="40"
  JWT_SECRET_NAME="orion-jwt-signing-secret-dev"
  METRICS_SECRET_NAME="orion-metrics-token-dev"
  SA_EMAIL="orion-backend-dev@${GCP_PROJECT_ID}.iam.gserviceaccount.com"
fi

echo "==> Building container image: ${IMAGE_URI}"
docker build -t "${IMAGE_URI}" ./backend

echo "==> Pushing container image to Artifact Registry"
docker push "${IMAGE_URI}"

echo "==> Deploying ${SERVICE_NAME} to Cloud Run (${GCP_REGION})"
gcloud run deploy "${SERVICE_NAME}" \
  --project="${GCP_PROJECT_ID}" \
  --region="${GCP_REGION}" \
  --image="${IMAGE_URI}" \
  --platform=managed \
  --allow-unauthenticated \
  --ingress=all \
  --service-account="${SA_EMAIL}" \
  --cpu=1 \
  --memory=512Mi \
  --concurrency=80 \
  --timeout=300 \
  --min-instances="${MIN_INSTANCES}" \
  --max-instances="${MAX_INSTANCES}" \
  --cpu-throttling \
  --session-affinity \
  --set-env-vars="NODE_ENV=${NODE_ENV_VALUE},PUBLIC_BASE_URL=${PUBLIC_BASE_URL},ALLOWED_CORS_ORIGINS=${ALLOWED_CORS_ORIGINS},FIREBASE_PROJECT_ID=${FIREBASE_PROJECT_ID},RATE_LIMIT_PER_MIN=${RATE_LIMIT},AUTH_RATE_LIMIT_PER_MIN=${AUTH_RATE_LIMIT}" \
  --set-secrets="JWT_SIGNING_SECRET=${JWT_SECRET_NAME}:latest,METRICS_BEARER_TOKEN=${METRICS_SECRET_NAME}:latest"

SERVICE_URL="$(gcloud run services describe "${SERVICE_NAME}" \
  --project="${GCP_PROJECT_ID}" \
  --region="${GCP_REGION}" \
  --format='value(status.url)')"

echo "==> Running post-deploy health & readiness smoke checks against ${SERVICE_URL}"
curl -fsS --max-time 10 "${SERVICE_URL}/health"
echo
curl -fsS --max-time 10 "${SERVICE_URL}/ready"
echo
echo "==> Deployed ${SERVICE_NAME} successfully: ${SERVICE_URL}"
