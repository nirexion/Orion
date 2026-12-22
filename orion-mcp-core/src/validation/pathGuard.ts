import fs from "node:fs/promises";
import path from "node:path";

export interface PathCheckSuccess {
  ok: true;
  /** Canonical, symlink-resolved path guaranteed to be inside sandboxRoot. */
  resolvedPath: string;
}

export interface PathCheckFailure {
  ok: false;
  reason: string;
}

export type PathCheckResult = PathCheckSuccess | PathCheckFailure;

function isWithinRoot(target: string, root: string, allowRoot: boolean): boolean {
  if (target === root) {
    return allowRoot;
  }
  const prefix = root.endsWith(path.sep) ? root : root + path.sep;
  return target.startsWith(prefix);
}

/**
 * Resolves `requestedPath` safely against `sandboxRoot`, following symlinks via
 * `fs.realpath`. Handles non-existent target files (for writes) by resolving the
 * deepest existing ancestor directory and checking the reconstructed path.
 *
 * Deny by default: any traversal, symlink escape, null byte, or unexpected OS error
 * returns `{ ok: false, reason }`.
 */
export async function resolveAndValidatePath(
  requestedPath: string,
  sandboxRoot: string,
  options: { allowRoot?: boolean; followLeafSymlink?: boolean } = {}
): Promise<PathCheckResult> {
  const allowRoot = options.allowRoot ?? false;
  const followLeafSymlink = options.followLeafSymlink ?? true;

  if (typeof requestedPath !== "string" || requestedPath.length === 0) {
    return { ok: false, reason: "Path must be a non-empty string." };
  }

  if (requestedPath.includes("\0")) {
    return { ok: false, reason: "Path contains illegal null byte." };
  }

  let rootReal: string;
  try {
    rootReal = await fs.realpath(sandboxRoot);
  } catch (err) {
    const message = err instanceof Error ? err.message : String(err);
    return {
      ok: false,
      reason: `Unable to verify sandbox root directory (${message}). Denying by default.`,
    };
  }

  const candidate = path.isAbsolute(requestedPath)
    ? path.resolve(requestedPath)
    : path.resolve(rootReal, requestedPath);

  if (!isWithinRoot(candidate, rootReal, allowRoot)) {
    return {
      ok: false,
      reason:
        candidate === rootReal && !allowRoot
          ? "Operation cannot target the sandbox root directory itself."
          : `Path '${requestedPath}' escapes the allowed sandbox root '${rootReal}'.`,
    };
  }

  // If deleting a symlink itself (not its target), resolve its parent directory
  // via realpath while keeping the leaf symlink name untouched.
  if (!followLeafSymlink) {
    const parentDir = path.dirname(candidate);
    const leafName = path.basename(candidate);
    let parentReal: string;
    try {
      parentReal = await fs.realpath(parentDir);
    } catch {
      return {
        ok: false,
        reason: `Parent directory for '${requestedPath}' could not be verified inside sandbox.`,
      };
    }
    const finalPath = path.resolve(parentReal, leafName);
    if (!isWithinRoot(finalPath, rootReal, false)) {
      return {
        ok: false,
        reason: `Path '${requestedPath}' resolves outside the allowed sandbox root '${rootReal}'.`,
      };
    }
    return { ok: true, resolvedPath: finalPath };
  }

  // Walk upward to the deepest existing ancestor so non-existent targets (e.g.
  // fs_write_file creating nested folders) are still protected against symlinked parents.
  const trailingSegments: string[] = [];
  let probe = candidate;

  while (true) {
    try {
      const realExisting = await fs.realpath(probe);
      const finalResolved =
        trailingSegments.length === 0
          ? realExisting
          : path.resolve(realExisting, ...trailingSegments);

      if (!isWithinRoot(finalResolved, rootReal, allowRoot)) {
        return {
          ok: false,
          reason:
            finalResolved === rootReal && !allowRoot
              ? "Operation cannot target the sandbox root directory itself."
              : `Path '${requestedPath}' resolves outside the allowed sandbox root (symlink escape blocked).`,
        };
      }

      return { ok: true, resolvedPath: finalResolved };
    } catch (err) {
      const code = (err as NodeJS.ErrnoException)?.code;
      if (code !== "ENOENT") {
        const message = err instanceof Error ? err.message : String(err);
        return {
          ok: false,
          reason: `Could not verify real path for '${requestedPath}' (${code ?? message}). Denying by default.`,
        };
      }

      const parent = path.dirname(probe);
      if (parent === probe) {
        return {
          ok: false,
          reason: `Path '${requestedPath}' could not be proven inside sandbox root. Denying by default.`,
        };
      }
      trailingSegments.unshift(path.basename(probe));
      probe = parent;
    }
  }
}
