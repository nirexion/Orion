# Orion User Guide

Orion turns your Android phone into a secure, owner-controlled **MCP device capability provider** so compatible external AI assistants (ChatGPT, Claude, Gemini, and other MCP clients) can perform approved device actions through your **public HTTPS MCP server**.

Orion is **not** an independent chatbot and does **not** store your AI conversation history.

---

## 1. First Launch & Onboarding

1. Open **Orion** on your Android device.
2. Step through the 4 onboarding cards explaining how Orion connects outbound to your public HTTPS MCP server and keeps you in control.
3. On the final **Ready to Pair** screen, tap **Set Public URL** (or **Get Started**) to enter your public HTTPS gateway URL (`https://...`).

## 2. Enable Required Android Permissions

Open the **Control** tab in the bottom navigation dock:
- **Accessibility Service** (optional, required only for UI observation, tapping, typing, and scrolling): tap to review the prominent disclosure, agree, and enable Orion in Android Accessibility Settings.
- **Display Over Other Apps** (optional): enables the floating Emergency Stop & status overlay HUD when automating across apps.
- **Notifications** (`POST_NOTIFICATIONS`, Android 13+): keeps the persistent bridge status & 1-tap Emergency Stop notification visible.
- Orion does **not** request broad photo/storage permissions (`READ_MEDIA_IMAGES`, `READ_EXTERNAL_STORAGE`).

## 3. Always-On Public MCP Connection

Once onboarding is finished and your **Public HTTPS MCP Gateway URL** is saved:
- Orion **automatically arms** its encrypted outbound `wss://` bridge when the app runs — there is **no manual "Start Server" button**.
- External AI clients connect only to your **public HTTPS endpoint** (`https://<your-host>/mcp`), never to local phone ports.
- **Dashboard statuses:**
  - **Setup Needed**: Enter your public HTTPS gateway URL using **Set Public URL**.
  - **Connecting**: Orion is opening its encrypted outbound tunnel.
  - **Public Live**: Connected and ready for authorized MCP requests.
  - **Paused**: Public endpoint remains live, while incoming device actions are temporarily held on your phone.
  - **Reconnecting**: Network dropped; Orion automatically retries outbound reconnection.
  - **Halted**: Emergency Stop is engaged. Tap **Resume Bridge** to reconnect.

## 4. Connecting External AI Clients

Open the **Connect** tab:
1. Tap **Copy URL** to copy your public `https://<your-host>/mcp` endpoint.
2. Expand the instructions for **ChatGPT**, **Claude**, **Gemini**, or **Other MCP Client**.
3. Follow the OAuth 2.1 PKCE consent flow (or Bearer token pairing if using a custom MCP client).
4. Active client sessions appear under **Active Sessions** where you can revoke any individual session or tap **Disconnect All Sessions**.
5. Tap **Rotate Token** anytime to invalidate the current pairing token immediately.

## 5. Monitoring Activity & Wire Telemetry

Open the **Activity** tab:
- **Operations**: Lists executed, blocked, approval-pending, and failed tool calls. Tap any card to expand client name, tier, timestamp, and summary details.
- **Wire Logs**: Shows HTTP method, endpoint path, status code, and latency without leaking secrets.
- Filter by **All**, **Verified**, **Approval**, **Blocked**, or **Error**.

## 6. Security Controls & Emergency Stop

Open the **Security** tab anytime:
- **Master Automation Switch**: Globally disables or enables all automated actions instantly.
- **Require Approval for Sensitive Actions (`T2`)**: Keeps UI taps, typing, scrolling, and sensitive actions behind explicit on-device Approve/Deny confirmation.
- **Per-Tool Permissions**: Expand the tool list to revoke or re-enable individual tools.
- **Emergency Stop**: Immediately halts active operations, disconnects outbound sessions, and cancels pending approvals.
- **Delete Operational Data**: Clears local in-memory logs and telemetry.

## 7. Troubleshooting

- **External AI says `DEVICE_OFFLINE`**: Check internet connectivity on your phone, verify the Dashboard shows **Public Live**, and confirm Emergency Stop is not active.
- **AI cannot reach Orion**: Confirm you pasted the **public `https://.../mcp`** URL (not a local IP like `192.168.x.x` or `127.0.0.1`).
- **Action blocked with `PERMISSION_DENIED`**: Check the **Control** tab for missing Android OS permissions and the **Security** tab for revoked tools or Master Switch off.
