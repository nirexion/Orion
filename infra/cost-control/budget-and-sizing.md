# Orion Cost Control & Resource Sizing Guide

Orion is architected to avoid unnecessary always-on servers and stay near zero cost at low traffic while scaling cleanly under load.

## Default Sizing by Environment

| Component | Dev (`orion-mcp-backend-dev`) | Prod (`orion-mcp-backend-prod`) | Why |
| :--- | :--- | :--- | :--- |
| Cloud Run Min Instances | `0` | `0` (`1` only if instant WS wakeups are required) | Scale-to-zero eliminates idle compute bills. |
| Cloud Run Max Instances | `2` | `10` | Hard ceiling prevents surprise bills from traffic spikes or abuse. |
| CPU / Memory | `1 vCPU / 512 MiB` | `1 vCPU / 512 MiB` | Node.js 22 MCP gateway stays well under 256 MiB typical RSS. |
| CPU Allocation | Request-only (`--cpu-throttling`) | Request-only (`--cpu-throttling`) | Billed only while processing requests or active streams. |
| Concurrency | `80` | `80` | High multiplexing per container keeps instance count low. |
| Artifact Registry | Cleanup policy (keep 30d tagged, prune 7d untagged) | Cleanup policy (keep 30d tagged, prune 7d untagged) | Prevents accumulating GBs of stale Docker layers. |
| Optional Edge Alt | Cloudflare Workers Free Plan (`orion-cloud-gateway/`) | Cloudflare Workers Free / Paid | Zero-cost public HTTPS/WSS edge relay alternative. |

## Recommended Budget Alert Setup

Create a billing alert in Google Cloud Billing (alerts at 50%, 80%, and 100% of monthly cap):

```bash
gcloud billing budgets create \
  --billing-account="$BILLING_ACCOUNT_ID" \
  --display-name="Orion Monthly Budget" \
  --budget-amount=25USD \
  --threshold-rule=percent=0.5 \
  --threshold-rule=percent=0.8 \
  --threshold-rule=percent=1.0
```

## Artifact Registry Cleanup Policy

```bash
gcloud artifacts repositories set-cleanup-policies orion \
  --project="$GCP_PROJECT_ID" \
  --location="asia-southeast1" \
  --policy=infra/cost-control/artifact-cleanup-policy.json
```

## Additional Cost Hygiene
- **Log Retention:** Lower Cloud Logging `_Default` bucket retention from 30 days to 14 days for dev environments.
- **No Always-On DB:** Android stores local operational data on-device (zero cloud userdata storage). When enabling Firestore for the backend relay, use the Native mode free tier (50k reads / 20k writes / 1 GiB storage per day).
- **Rate Limits:** Strict per-IP limits (`AUTH_RATE_LIMIT_PER_MIN=20`, `RATE_LIMIT_PER_MIN=60`) block runaway traffic before it triggers horizontal scaling.
