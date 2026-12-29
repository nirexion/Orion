/**
 * Pluggable persistence boundary matching Orion's metadata-only schema.
 *
 * Default runtime uses [InMemoryStorageAdapter] (zero external credentials needed).
 * In Cloud Run deployments backed by Firestore, implement [OrionStorageAdapter]
 * against:
 *   - `users/{userId}`
 *   - `users/{userId}/devices/{deviceId}`
 *   - `users/{userId}/auditEvents/{eventId}`
 *
 * Conversation history, screenshots, and raw tool arguments are NEVER stored.
 */

export interface StoredUserRecord {
  userId: string;
  email: string;
  displayName: string;
  passwordHash: string;
  createdAt: number;
  revocationEpoch: number;
}

export interface StoredDeviceRecord {
  deviceId: string;
  userId: string;
  deviceName: string;
  platform: "android";
  model?: string;
  androidVersion?: string;
  capabilities: string[];
  status: "registered" | "paired" | "revoked";
  revocationEpoch: number;
  registeredAt: number;
  pairedAt?: number;
  revokedAt?: number;
}

export interface OrionStorageAdapter {
  readonly driver: "memory" | "firestore";
  saveUser(user: StoredUserRecord): void;
  getUserById(userId: string): StoredUserRecord | null;
  getUserByEmail(email: string): StoredUserRecord | null;
  saveDevice(device: StoredDeviceRecord): void;
  getDevice(userId: string, deviceId: string): StoredDeviceRecord | null;
  listDevices(userId: string): StoredDeviceRecord[];
}

export class InMemoryStorageAdapter implements OrionStorageAdapter {
  readonly driver = "memory" as const;
  private readonly usersById = new Map<string, StoredUserRecord>();
  private readonly usersByEmail = new Map<string, string>();
  private readonly devices = new Map<string, StoredDeviceRecord>();

  private deviceKey(userId: string, deviceId: string): string {
    return `${userId}:${deviceId}`;
  }

  saveUser(user: StoredUserRecord): void {
    this.usersById.set(user.userId, { ...user });
    this.usersByEmail.set(user.email.toLowerCase(), user.userId);
  }

  getUserById(userId: string): StoredUserRecord | null {
    const rec = this.usersById.get(userId);
    return rec ? { ...rec } : null;
  }

  getUserByEmail(email: string): StoredUserRecord | null {
    const id = this.usersByEmail.get(email.toLowerCase());
    return id ? this.getUserById(id) : null;
  }

  saveDevice(device: StoredDeviceRecord): void {
    this.devices.set(this.deviceKey(device.userId, device.deviceId), {
      ...device,
      capabilities: [...device.capabilities],
    });
  }

  getDevice(userId: string, deviceId: string): StoredDeviceRecord | null {
    const rec = this.devices.get(this.deviceKey(userId, deviceId));
    return rec ? { ...rec, capabilities: [...rec.capabilities] } : null;
  }

  listDevices(userId: string): StoredDeviceRecord[] {
    const out: StoredDeviceRecord[] = [];
    for (const d of this.devices.values()) {
      if (d.userId === userId) {
        out.push({ ...d, capabilities: [...d.capabilities] });
      }
    }
    return out;
  }
}
