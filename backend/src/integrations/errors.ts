/**
 * Standardized Orion External AI Integration error codes.
 * Every MCP & REST error maps cleanly to one of these canonical codes.
 */
export const INTEGRATION_ERROR_CODES = [
  "UNSUPPORTED_MCP_CLIENT",
  "AUTHENTICATION_FAILURE",
  "DEVICE_OFFLINE",
  "PERMISSION_DENIED",
  "TOOL_UNAVAILABLE",
  "EXECUTION_TIMEOUT",
] as const;

export type IntegrationErrorCode = (typeof INTEGRATION_ERROR_CODES)[number];

export interface NormalizedIntegrationError {
  code: IntegrationErrorCode;
  rawCode: string;
  httpStatus: number;
  message: string;
  retryable: boolean;
}

export function normalizeIntegrationError(
  rawCode: string | undefined,
  rawMessage?: string
): NormalizedIntegrationError {
  const code = (rawCode || "EXECUTION_FAILED").toUpperCase();

  if (
    code === "UNSUPPORTED_MCP_CLIENT" ||
    code === "UNSUPPORTED_PROTOCOL_VERSION" ||
    code === "UNSUPPORTED_TRANSPORT"
  ) {
    return {
      code: "UNSUPPORTED_MCP_CLIENT",
      rawCode: code,
      httpStatus: 400,
      message: rawMessage || "Client transport, host surface, or MCP protocol version is not supported.",
      retryable: false,
    };
  }

  if (
    code === "AUTHENTICATION_FAILURE" ||
    code === "UNAUTHORIZED" ||
    code === "INVALID_TOKEN" ||
    code === "INVALID_TOKEN_SIGNATURE" ||
    code === "TOKEN_EXPIRED" ||
    code === "TOKEN_EXPIRED_OR_WRONG_TYPE" ||
    code === "TOKEN_REVOKED" ||
    code === "INVALID_CREDENTIALS" ||
    code === "INVALID_GRANT" ||
    code === "INVALID_GRANT_REUSED"
  ) {
    return {
      code: "AUTHENTICATION_FAILURE",
      rawCode: code,
      httpStatus: 401,
      message: rawMessage || "Authentication failed. Re-authorize via OAuth 2.1 or provide a valid active token.",
      retryable: false,
    };
  }

  if (code === "DEVICE_OFFLINE" || code === "SOCKET_CLOSED") {
    return {
      code: "DEVICE_OFFLINE",
      rawCode: code,
      httpStatus: 503,
      message: rawMessage || "Paired Android device is currently offline. Reconnect Orion on the device and retry.",
      retryable: true,
    };
  }

  if (
    code === "PERMISSION_DENIED" ||
    code === "PERMISSION_MISSING" ||
    code === "ANDROID_PERMISSION_DENIED" ||
    code === "DEVICE_REVOKED" ||
    code === "FORBIDDEN" ||
    code === "ACCESSIBILITY_REQUIRED" ||
    code === "SAF_URI_NOT_GRANTED"
  ) {
    return {
      code: "PERMISSION_DENIED",
      rawCode: code,
      httpStatus: 403,
      message: rawMessage || "Operation denied due to missing OAuth scope, revoked device, or ungranted Android permission.",
      retryable: false,
    };
  }

  if (
    code === "TOOL_UNAVAILABLE" ||
    code === "UNKNOWN_TOOL" ||
    code === "UNSUPPORTED_ON_OS" ||
    code === "BLOCKED_BY_POLICY"
  ) {
    return {
      code: "TOOL_UNAVAILABLE",
      rawCode: code,
      httpStatus: 404,
      message: rawMessage || "Requested tool is unavailable, not implemented, or blocked by Android/Orion policy.",
      retryable: false,
    };
  }

  if (code === "EXECUTION_TIMEOUT" || code === "COMMAND_TIMEOUT" || code === "HEARTBEAT_TIMEOUT") {
    return {
      code: "EXECUTION_TIMEOUT",
      rawCode: code,
      httpStatus: 504,
      message: rawMessage || "Timed out waiting for Android device execution result.",
      retryable: true,
    };
  }

  if (code === "RATE_LIMITED") {
    return {
      code: "PERMISSION_DENIED",
      rawCode: code,
      httpStatus: 429,
      message: rawMessage || "Rate limit exceeded. Slow down and retry after the Retry-After window.",
      retryable: true,
    };
  }

  return {
    code: "TOOL_UNAVAILABLE",
    rawCode: code,
    httpStatus: 400,
    message: rawMessage || code,
    retryable: false,
  };
}
