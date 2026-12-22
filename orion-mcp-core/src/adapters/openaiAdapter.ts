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
 * OpenAI Chat Completions tool_call shape:
 *   { id: "call_...", type: "function", function: { name: "...", arguments: "{...}" } }
 */
export const openAIChatToolCallSchema = z.object({
  id: z.string().min(1),
  type: z.literal("function"),
  function: z.object({
    name: z.string().min(1),
    arguments: z.string(),
  }),
});

/**
 * OpenAI Responses API function_call output item shape:
 *   { type: "function_call", call_id: "call_...", name: "...", arguments: "{...}" }
 */
export const openAIResponsesFunctionCallSchema = z.object({
  type: z.literal("function_call"),
  call_id: z.string().min(1),
  name: z.string().min(1),
  arguments: z.string(),
});

export const openAIAdapterRequestSchema = z
  .object({
    format: z.enum(["chat", "responses"]).optional(),
    model: z.string().min(1).max(128).optional(),
    session_id: z.string().min(1).max(128).optional(),
    tool_calls: z.array(openAIChatToolCallSchema).max(32).optional(),
    output: z.array(z.unknown()).max(64).optional(),
  })
  .strict();

export interface OpenAIChatToolMessage {
  role: "tool";
  tool_call_id: string;
  content: string;
}

export interface OpenAIResponsesFunctionOutput {
  type: "function_call_output";
  call_id: string;
  output: string;
}

export interface OpenAIAdapterResponse {
  provider: "openai";
  model: string;
  session_id: string;
  format: "chat" | "responses";
  /** Ready to append straight to OpenAI Chat Completions `messages` or Responses `input`. */
  tool_outputs: Array<OpenAIChatToolMessage | OpenAIResponsesFunctionOutput>;
  /** Canonical outcomes included for caller visibility and logging. */
  results: CanonicalToolResponse[];
}

interface ParsedOpenAICall {
  callId: string;
  toolName: string;
  rawArguments: string;
}

function parseArgumentsJson(raw: string): { ok: true; value: unknown } | { ok: false; error: string } {
  try {
    return { ok: true, value: JSON.parse(raw) };
  } catch (err) {
    const message = err instanceof Error ? err.message : String(err);
    return { ok: false, error: `Invalid JSON in tool call arguments: ${message}` };
  }
}

function formatOutcomePayload(response: CanonicalToolResponse): string {
  const { outcome } = response;
  if (outcome.status === "ok") {
    return JSON.stringify(outcome.data);
  }
  if (outcome.status === "awaiting_approval") {
    return JSON.stringify({
      status: "awaiting_approval",
      action_id: outcome.action_id,
      tier: outcome.tier,
      message: outcome.message,
    });
  }
  return JSON.stringify({
    status: "rejected",
    stage: outcome.stage,
    reason: outcome.reason,
  });
}

function extractCalls(
  body: z.infer<typeof openAIAdapterRequestSchema>
): { format: "chat" | "responses"; calls: ParsedOpenAICall[] } {
  if (body.tool_calls && body.tool_calls.length > 0) {
    return {
      format: body.format ?? "chat",
      calls: body.tool_calls.map((tc) => ({
        callId: tc.id,
        toolName: tc.function.name,
        rawArguments: tc.function.arguments,
      })),
    };
  }

  if (body.output && body.output.length > 0) {
    const calls: ParsedOpenAICall[] = [];
    for (const item of body.output) {
      const parsed = openAIResponsesFunctionCallSchema.safeParse(item);
      if (parsed.success) {
        calls.push({
          callId: parsed.data.call_id,
          toolName: parsed.data.name,
          rawArguments: parsed.data.arguments,
        });
      }
    }
    if (calls.length === 0) {
      throw new Error(
        "No valid 'function_call' items found in OpenAI Responses API 'output' array."
      );
    }
    return {
      format: body.format ?? "responses",
      calls,
    };
  }

  throw new Error(
    "OpenAI adapter request must include either 'tool_calls' (Chat Completions) or 'output' containing 'function_call' items (Responses API)."
  );
}

/**
 * Translates OpenAI Chat Completions `tool_calls` or Responses API `function_call`
 * payloads into Orion's canonical request shape, routes every call through the
 * existing `executeWithValidation()` middleware, and translates results back into
 * OpenAI's expected tool-response format.
 */
export async function handleOpenAIToolCalls(
  deps: AdapterPipelineDeps,
  rawBody: unknown,
  headerIdentity: { model?: string; sessionId?: string } = {}
): Promise<OpenAIAdapterResponse> {
  const body = openAIAdapterRequestSchema.parse(rawBody);
  const { format, calls } = extractCalls(body);

  // Provider is always fixed to "openai" at the adapter boundary
  const identity: RequestIdentity = {
    provider: "openai",
    model: sanitizeIdentityValue(headerIdentity.model ?? body.model, "openai-unknown"),
    sessionId: sanitizeIdentityValue(
      headerIdentity.sessionId ?? body.session_id,
      "openai-session-unspecified"
    ),
  };

  const results: CanonicalToolResponse[] = [];
  const toolOutputs: Array<OpenAIChatToolMessage | OpenAIResponsesFunctionOutput> = [];

  for (const call of calls) {
    const parsedArgs = parseArgumentsJson(call.rawArguments);

    const canonicalReq: CanonicalToolRequest = {
      callId: call.callId,
      toolName: call.toolName,
      // On malformed JSON, pass the raw string into the middleware so it still
      // rejects at Stage 1 (schema) AND records an audit_log entry with zero bypass.
      arguments: parsedArgs.ok ? parsedArgs.value : call.rawArguments,
      identity,
    };

    const canonicalRes = await executeCanonicalToolCall(deps, canonicalReq);
    if (!parsedArgs.ok && canonicalRes.outcome.status === "rejected") {
      canonicalRes.outcome = {
        ...canonicalRes.outcome,
        reason: parsedArgs.error,
      };
    }

    results.push(canonicalRes);
    const payload = formatOutcomePayload(canonicalRes);

    if (format === "responses") {
      toolOutputs.push({
        type: "function_call_output",
        call_id: call.callId,
        output: payload,
      });
    } else {
      toolOutputs.push({
        role: "tool",
        tool_call_id: call.callId,
        content: payload,
      });
    }
  }

  return {
    provider: "openai",
    model: identity.model,
    session_id: identity.sessionId,
    format,
    tool_outputs: toolOutputs,
    results,
  };
}
