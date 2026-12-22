import { z } from "zod";
import { TOOL_REGISTRY, type ToolDefinition } from "../registry/toolRegistry.js";

export interface JsonSchemaObject {
  type: "object";
  properties: Record<string, unknown>;
  required?: string[];
  additionalProperties: boolean;
}

export interface OpenAIChatTool {
  type: "function";
  function: {
    name: string;
    description: string;
    parameters: JsonSchemaObject;
    strict: true;
  };
}

export interface OpenAIResponsesTool {
  type: "function";
  name: string;
  description: string;
  parameters: JsonSchemaObject;
  strict: true;
}

export interface GeminiSchemaProperty {
  type: string;
  description?: string;
  items?: GeminiSchemaProperty;
  properties?: Record<string, GeminiSchemaProperty>;
  required?: string[];
  enum?: string[];
}

export interface GeminiFunctionDeclaration {
  name: string;
  description: string;
  parameters: {
    type: "OBJECT";
    properties: Record<string, GeminiSchemaProperty>;
    required?: string[];
  };
}

export interface GeminiToolBundle {
  functionDeclarations: GeminiFunctionDeclaration[];
}

function getRegistryEntries(): ToolDefinition[] {
  return Object.values(TOOL_REGISTRY);
}

/**
 * Derives a clean JSON Schema object directly from a tool's Zod schema in
 * `TOOL_REGISTRY`. Keeping this derived from the single source of truth means
 * adding a new tool only requires editing `src/registry/toolRegistry.ts`.
 */
function stripOpenAIUnsupportedKeywords(prop: unknown): unknown {
  if (!prop || typeof prop !== "object") {
    return prop;
  }
  const obj = { ...(prop as Record<string, unknown>) };
  delete obj.minLength;
  delete obj.maxLength;
  delete obj.minimum;
  delete obj.maximum;
  if (obj.properties && typeof obj.properties === "object") {
    const cleaned: Record<string, unknown> = {};
    for (const [k, v] of Object.entries(obj.properties as Record<string, unknown>)) {
      cleaned[k] = stripOpenAIUnsupportedKeywords(v);
    }
    obj.properties = cleaned;
  }
  if (obj.items) {
    obj.items = stripOpenAIUnsupportedKeywords(obj.items);
  }
  return obj;
}

function zodToObjectJsonSchema(
  schema: z.ZodTypeAny,
  options: { openAIStrict?: boolean } = {}
): JsonSchemaObject {
  const raw = z.toJSONSchema(schema) as Record<string, unknown>;
  const rawProps =
    raw.properties && typeof raw.properties === "object"
      ? (raw.properties as Record<string, unknown>)
      : {};
  const properties: Record<string, unknown> = {};
  for (const [k, v] of Object.entries(rawProps)) {
    properties[k] = options.openAIStrict ? stripOpenAIUnsupportedKeywords(v) : v;
  }
  const required = Array.isArray(raw.required)
    ? raw.required.filter((item): item is string => typeof item === "string")
    : [];

  return {
    type: "object",
    properties,
    ...(required.length > 0 ? { required } : {}),
    additionalProperties: false,
  };
}

function toGeminiType(type: unknown): string {
  switch (type) {
    case "string":
      return "STRING";
    case "number":
      return "NUMBER";
    case "integer":
      return "INTEGER";
    case "boolean":
      return "BOOLEAN";
    case "array":
      return "ARRAY";
    case "object":
      return "OBJECT";
    default:
      return "STRING";
  }
}

function convertPropertyToGemini(rawProp: unknown): GeminiSchemaProperty {
  if (!rawProp || typeof rawProp !== "object") {
    return { type: "STRING" };
  }
  const prop = rawProp as Record<string, unknown>;
  const result: GeminiSchemaProperty = {
    type: toGeminiType(prop.type),
  };
  if (typeof prop.description === "string") {
    result.description = prop.description;
  }
  if (Array.isArray(prop.enum)) {
    result.enum = prop.enum.filter((v): v is string => typeof v === "string");
  }
  if (prop.type === "array" && prop.items) {
    result.items = convertPropertyToGemini(prop.items);
  }
  if (prop.type === "object" && prop.properties && typeof prop.properties === "object") {
    const nested: Record<string, GeminiSchemaProperty> = {};
    for (const [k, v] of Object.entries(prop.properties as Record<string, unknown>)) {
      nested[k] = convertPropertyToGemini(v);
    }
    result.properties = nested;
    if (Array.isArray(prop.required)) {
      result.required = prop.required.filter((v): v is string => typeof v === "string");
    }
  }
  return result;
}

/**
 * OpenAI Chat Completions API `tools` payload, derived from TOOL_REGISTRY.
 */
export function toOpenAIChatTools(): OpenAIChatTool[] {
  return getRegistryEntries().map((tool) => ({
    type: "function",
    function: {
      name: tool.name,
      description: `[${tool.riskTier}] ${tool.description}`,
      parameters: zodToObjectJsonSchema(tool.inputSchema, { openAIStrict: true }),
      strict: true,
    },
  }));
}

/**
 * OpenAI Responses API `tools` payload, derived from TOOL_REGISTRY.
 */
export function toOpenAIResponsesTools(): OpenAIResponsesTool[] {
  return getRegistryEntries().map((tool) => ({
    type: "function",
    name: tool.name,
    description: `[${tool.riskTier}] ${tool.description}`,
    parameters: zodToObjectJsonSchema(tool.inputSchema, { openAIStrict: true }),
    strict: true,
  }));
}

/**
 * Google Gemini `generateContent` `tools` payload, derived from TOOL_REGISTRY.
 * Note: Gemini's `parameters` schema omits `$schema` and `additionalProperties`;
 * strict extra-field rejection (including spoofed `tier` hints) still runs
 * server-side inside `src/validation/middleware.ts`.
 */
export function toGeminiTools(): GeminiToolBundle[] {
  const functionDeclarations: GeminiFunctionDeclaration[] = getRegistryEntries().map(
    (tool) => {
      const jsonSchema = zodToObjectJsonSchema(tool.inputSchema);
      const properties: Record<string, GeminiSchemaProperty> = {};
      for (const [key, value] of Object.entries(jsonSchema.properties)) {
        properties[key] = convertPropertyToGemini(value);
      }

      return {
        name: tool.name,
        description: `[${tool.riskTier}] ${tool.description}`,
        parameters: {
          type: "OBJECT",
          properties,
          ...(jsonSchema.required ? { required: jsonSchema.required } : {}),
        },
      };
    }
  );

  return [{ functionDeclarations }];
}
