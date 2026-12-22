import { z } from "zod";
import {
  executeCanonicalToolCall,
  sanitizeIdentityValue,
  type AdapterPipelineDeps,
  type CanonicalToolRequest,
  type CanonicalToolResponse,
  type RequestIdentity,
} from "./canonical.js";

/**
 * Gemini `functionCall` payload shape (inside `candidates[].content.parts[]`):
 *   { name: "fs_read_file", args: { path: "notes.txt" }, id?: "..." }
 */
export const geminiFunctionCallSchema = z.object({
  id: z.string().min(1).optional(),
  name: z.string().min(1),
  args: z.unknown().optional(),
});

export const geminiAdapterRequestSchema = z
  .object({
    model: z.string().min(1).max(128).optional(),
    session_id: z.string().min(1).max(128).optional(),
    function_calls: z.array(geminiFunctionCallSchema).max(32).optional(),
    /** Optional raw Gemini `content.parts` array containing `{ functionCall: ... }` items. */
    parts: z.array(z.unknown()).max(64).optional(),
  })
  .strict();

export interface GeminiFunctionResponsePart {
  functionResponse: {
    name: string;
    id?: string;
    response: Record<string, unknown>;
  };
}

export interface GeminiAdapterResponse {
  provider: "gemini";
  model: string;
  session_id: string;
  /** Ready to send back as `contents: [{ role: "user", parts: response_parts }]`. */
  response_parts: GeminiFunctionResponsePart[];
  /** Canonical outcomes included for caller visibility and logging. */
  results: CanonicalToolResponse[];
}

function extractGeminiCalls(
  body: z.infer<typeof geminiAdapterRequestSchema>
): Array<z.infer<typeof geminiFunctionCallSchema>> {
  if (body.function_calls && body.function_calls.length > 0) {
    return body.function_calls;
  }

  if (body.parts && body.parts.length > 0) {
    const calls: Array<z.infer<typeof geminiFunctionCallSchema>> = [];
    for (const part of body.parts) {
      if (part && typeof part === "object" && "functionCall" in part) {
        const parsed = geminiFunctionCallSchema.safeParse(
          (part as { functionCall: unknown }).functionCall
        );
        if (parsed.success) {
          calls.push(parsed.data);
        }
      }
    }
    if (calls.length === 0) {
      throw new Error(
        "No valid 'functionCall' entries found in Gemini 'parts' array."
      );
    }
    return calls;
  }

  throw new Error(
    "Gemini adapter request must include either 'function_calls' or 'parts' containing '{ functionCall }' items."
  );
}

function formatGeminiResponseObject(
  response: CanonicalToolResponse
): Record<string, unknown> {
  const { outcome } = response;
  if (outcome.status === "ok") {
    if (outcome.data && typeof outcome.data === "object" && !Array.isArray(outcome.data)) {
      return { status: "ok", result: outcome.data };
    }
    return { status: "ok", result: outcome.data };
  }
  if (outcome.status === "awaiting_approval") {
    return {
      status: "awaiting_approval",
      action_id: outcome.action_id,
      tier: outcome.tier,
      message: outcome.message,
    };
  }
  return {
    status: "rejected",
    stage: outcome.stage,
    reason: outcome.reason,
  };
}

/**
 * Translates Google Gemini `functionCall` payloads into Orion's canonical
 * request shape, routes every call through the existing `executeWithValidation()`
 * middleware, and translates results back into Gemini `functionResponse` parts.
 */
export async function handleGeminiFunctionCalls(
  deps: AdapterPipelineDeps,
  rawBody: unknown,
  headerIdentity: { model?: string; sessionId?: string } = {}
): Promise<GeminiAdapterResponse> {
  const body = geminiAdapterRequestSchema.parse(rawBody);
  const calls = extractGeminiCalls(body);

  // Provider is always fixed to "gemini" at the adapter boundary
  const identity: RequestIdentity = {
    provider: "gemini",
    model: sanitizeIdentityValue(headerIdentity.model ?? body.model, "gemini-unknown"),
    sessionId: sanitizeIdentityValue(
      headerIdentity.sessionId ?? body.session_id,
      "gemini-session-unspecified"
    ),
  };

  const results: CanonicalToolResponse[] = [];
  const responseParts: GeminiFunctionResponsePart[] = [];

  for (const call of calls) {
    const canonicalReq: CanonicalToolRequest = {
      callId: call.id ?? null,
      toolName: call.name,
      arguments: call.args ?? {},
      identity,
    };

    const canonicalRes = await executeCanonicalToolCall(deps, canonicalReq);
    results.push(canonicalRes);

    responseParts.push({
      functionResponse: {
        name: call.name,
        ...(call.id ? { id: call.id } : {}),
        response: formatGeminiResponseObject(canonicalRes),
      },
    });
  }

  return {
    provider: "gemini",
    model: identity.model,
    session_id: identity.sessionId,
    response_parts: responseParts,
    results,
  };
}
