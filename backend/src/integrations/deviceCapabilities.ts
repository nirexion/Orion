export interface AndroidPermissionSnapshot {
  /** Whether Android AccessibilityService is enabled & connected */
  accessibilityEnabled: boolean;
  /** Whether the user granted Draw Over Other Apps (optional for overlay HUD) */
  overlayGranted?: boolean;
  /** Whether Android POST_NOTIFICATIONS is granted */
  notificationsGranted?: boolean;
  /** Whether NotificationListenerService is enabled */
  notificationListenerEnabled?: boolean;
  /** Whether MediaProjection capture is active for current session */
  screenCaptureActive?: boolean;
  /** Whether at least one user-granted SAF document tree URI exists */
  safFolderGranted?: boolean;
  /** Android SDK API level reported by the device (e.g. 34, 35, 36) */
  androidSdk?: number;
  /** True when the user triggered Emergency Stop on device */
  emergencyStopped?: boolean;
  /** True when the device owner paused automation */
  paused?: boolean;
  /** Timestamp when the device reported this snapshot */
  reportedAtMs: number;
}

export type ToolAvailabilityStatus = "available" | "missing_permission" | "device_offline" | "paused_or_stopped" | "unknown_device_state";

export interface ToolPermissionEvaluation {
  available: boolean;
  status: ToolAvailabilityStatus;
  missingPermissions: string[];
  requiredAndroidPermissions: string[];
  reason: string | null;
}

/**
 * Authoritative mapping from Orion MCP tool name to required Android runtime capabilities.
 */
export const TOOL_REQUIRED_ANDROID_CAPABILITIES: Readonly<Record<string, readonly string[]>> = Object.freeze({
  device_get_info: [],
  device_get_battery: [],
  device_get_network_status: [],
  device_list_apps: [],
  device_launch_app: [],
  device_get_screen: ["accessibility"],
  device_tap: ["accessibility"],
  device_scroll: ["accessibility"],
  device_type_text: ["accessibility"],
  device_press_navigation: ["accessibility"],
  device_list_files: [],
  device_read_file: [],
  device_create_file: [],
  device_open_settings: [],
});

/**
 * Tracks actual Android permission snapshots reported by paired devices over WSS.
 * Never invents permissions — when a device has not reported capabilities yet,
 * availability accurately reports "unknown_device_state" or "device_offline".
 */
export class DeviceCapabilityStore {
  private readonly snapshots = new Map<string, AndroidPermissionSnapshot>();

  private key(userId: string, deviceId: string): string {
    return `${userId}:${deviceId}`;
  }

  recordReport(userId: string, deviceId: string, partial: Partial<AndroidPermissionSnapshot>): AndroidPermissionSnapshot {
    const k = this.key(userId, deviceId);
    const existing = this.snapshots.get(k);
    const next: AndroidPermissionSnapshot = {
      accessibilityEnabled:
        typeof partial.accessibilityEnabled === "boolean"
          ? partial.accessibilityEnabled
          : existing?.accessibilityEnabled ?? false,
      overlayGranted:
        typeof partial.overlayGranted === "boolean" ? partial.overlayGranted : existing?.overlayGranted,
      notificationsGranted:
        typeof partial.notificationsGranted === "boolean"
          ? partial.notificationsGranted
          : existing?.notificationsGranted,
      notificationListenerEnabled:
        typeof partial.notificationListenerEnabled === "boolean"
          ? partial.notificationListenerEnabled
          : existing?.notificationListenerEnabled,
      screenCaptureActive:
        typeof partial.screenCaptureActive === "boolean"
          ? partial.screenCaptureActive
          : existing?.screenCaptureActive,
      safFolderGranted:
        typeof partial.safFolderGranted === "boolean" ? partial.safFolderGranted : existing?.safFolderGranted,
      androidSdk:
        typeof partial.androidSdk === "number" && Number.isFinite(partial.androidSdk)
          ? Math.round(partial.androidSdk)
          : existing?.androidSdk,
      emergencyStopped:
        typeof partial.emergencyStopped === "boolean" ? partial.emergencyStopped : existing?.emergencyStopped,
      paused: typeof partial.paused === "boolean" ? partial.paused : existing?.paused,
      reportedAtMs: Date.now(),
    };
    this.snapshots.set(k, next);
    return { ...next };
  }

  getSnapshot(userId: string, deviceId: string): AndroidPermissionSnapshot | null {
    const rec = this.snapshots.get(this.key(userId, deviceId));
    return rec ? { ...rec } : null;
  }

  clearDevice(userId: string, deviceId: string): void {
    this.snapshots.delete(this.key(userId, deviceId));
  }

  evaluateTool(
    toolName: string,
    online: boolean,
    snapshot: AndroidPermissionSnapshot | null,
    grantedScopes?: readonly string[],
    requiredScope?: string
  ): ToolPermissionEvaluation {
    const requiredAndroidPermissions = [...(TOOL_REQUIRED_ANDROID_CAPABILITIES[toolName] ?? [])];
    const missing: string[] = [];

    if (grantedScopes && requiredScope && !grantedScopes.includes(requiredScope)) {
      missing.push(`oauth_scope:${requiredScope}`);
    }

    if (!online) {
      return {
        available: false,
        status: "device_offline",
        missingPermissions: missing,
        requiredAndroidPermissions,
        reason: "Paired Android device is offline.",
      };
    }

    if (!snapshot) {
      return {
        available: missing.length === 0,
        status: missing.length > 0 ? "missing_permission" : "unknown_device_state",
        missingPermissions: missing,
        requiredAndroidPermissions,
        reason:
          missing.length > 0
            ? `Missing OAuth scope: ${requiredScope}`
            : "Device has not sent a runtime permission snapshot yet.",
      };
    }

    if (snapshot.emergencyStopped || snapshot.paused) {
      return {
        available: false,
        status: "paused_or_stopped",
        missingPermissions: missing,
        requiredAndroidPermissions,
        reason: snapshot.emergencyStopped
          ? "Emergency Stop is active on the Android device."
          : "Automation is paused by the device owner.",
      };
    }

    if (requiredAndroidPermissions.includes("accessibility") && !snapshot.accessibilityEnabled) {
      missing.push("android:accessibility_service");
    }

    if (missing.length > 0) {
      return {
        available: false,
        status: "missing_permission",
        missingPermissions: missing,
        requiredAndroidPermissions,
        reason: `Missing required permission(s): ${missing.join(", ")}`,
      };
    }

    return {
      available: true,
      status: "available",
      missingPermissions: [],
      requiredAndroidPermissions,
      reason: null,
    };
  }
}
