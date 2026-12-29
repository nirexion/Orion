import { TOOL_REGISTRY } from "../registry/toolRegistry.js";

export interface UserSecurityControlsSnapshot {
  userId: string;
  masterAutomationEnabled: boolean;
  revokedTools: string[];
  updatedAt: string;
}

interface UserControlState {
  masterAutomationEnabled: boolean;
  revokedTools: Set<string>;
  updatedAtMs: number;
}

/**
 * Per-user runtime security control store enforcing:
 * - Master automation switch (separate from emergency stop / token revocation)
 * - Individual tool permission revocation (per-tool allow/deny overrides)
 *
 * All lookups validate own properties against [TOOL_REGISTRY].
 */
export class SecurityControlStore {
  private readonly states = new Map<string, UserControlState>();

  private getOrCreate(userId: string): UserControlState {
    let state = this.states.get(userId);
    if (!state) {
      state = {
        masterAutomationEnabled: true,
        revokedTools: new Set(),
        updatedAtMs: Date.now(),
      };
      this.states.set(userId, state);
    }
    return state;
  }

  isMasterAutomationEnabled(userId: string): boolean {
    return this.states.get(userId)?.masterAutomationEnabled ?? true;
  }

  setMasterAutomationEnabled(userId: string, enabled: boolean): UserSecurityControlsSnapshot {
    const state = this.getOrCreate(userId);
    state.masterAutomationEnabled = Boolean(enabled);
    state.updatedAtMs = Date.now();
    return this.getSnapshot(userId);
  }

  isToolRevoked(userId: string, toolName: string): boolean {
    return this.states.get(userId)?.revokedTools.has(toolName) ?? false;
  }

  setToolAllowed(userId: string, toolName: string, allowed: boolean): UserSecurityControlsSnapshot {
    if (!Object.hasOwn(TOOL_REGISTRY, toolName)) {
      throw new Error(`UNKNOWN_TOOL:${toolName}`);
    }
    const state = this.getOrCreate(userId);
    if (allowed) {
      state.revokedTools.delete(toolName);
    } else {
      state.revokedTools.add(toolName);
    }
    state.updatedAtMs = Date.now();
    return this.getSnapshot(userId);
  }

  listRevokedTools(userId: string): string[] {
    const state = this.states.get(userId);
    return state ? [...state.revokedTools].sort() : [];
  }

  getSnapshot(userId: string): UserSecurityControlsSnapshot {
    const state = this.states.get(userId);
    return {
      userId,
      masterAutomationEnabled: state?.masterAutomationEnabled ?? true,
      revokedTools: state ? [...state.revokedTools].sort() : [],
      updatedAt: new Date(state?.updatedAtMs ?? Date.now()).toISOString(),
    };
  }

  deleteForUser(userId: string): void {
    this.states.delete(userId);
  }
}
