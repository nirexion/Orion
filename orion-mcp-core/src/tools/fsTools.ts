import fs from "node:fs/promises";
import path from "node:path";
import type {
  FsDeleteFileInput,
  FsListDirInput,
  FsReadFileInput,
  FsWriteFileInput,
  RegisteredToolName,
} from "../registry/toolRegistry.js";
import { resolveAndValidatePath } from "../validation/pathGuard.js";

const MAX_READ_BYTES = 2 * 1024 * 1024;

export interface DirEntryInfo {
  name: string;
  type: "file" | "directory" | "symlink" | "other";
  sizeBytes?: number;
}

export async function executeFsListDir(
  input: FsListDirInput,
  resolvedPath: string,
  sandboxRoot: string
): Promise<{ path: string; entries: DirEntryInfo[] }> {
  const stat = await fs.stat(resolvedPath);
  if (!stat.isDirectory()) {
    throw new Error(`'${input.path}' is not a directory.`);
  }

  const dirents = await fs.readdir(resolvedPath, { withFileTypes: true });
  const entries: DirEntryInfo[] = [];

  for (const dirent of dirents.sort((a, b) => a.name.localeCompare(b.name))) {
    const entryPath = path.join(resolvedPath, dirent.name);
    if (dirent.isDirectory()) {
      entries.push({ name: dirent.name, type: "directory" });
    } else if (dirent.isFile()) {
      const s = await fs.stat(entryPath);
      entries.push({ name: dirent.name, type: "file", sizeBytes: s.size });
    } else if (dirent.isSymbolicLink()) {
      entries.push({ name: dirent.name, type: "symlink" });
    } else {
      entries.push({ name: dirent.name, type: "other" });
    }
  }

  return {
    path: path.relative(sandboxRoot, resolvedPath) || ".",
    entries,
  };
}

export async function executeFsReadFile(
  input: FsReadFileInput,
  resolvedPath: string,
  sandboxRoot: string
): Promise<{ path: string; sizeBytes: number; content: string }> {
  const stat = await fs.stat(resolvedPath);
  if (!stat.isFile()) {
    throw new Error(`'${input.path}' is not a regular file.`);
  }
  if (stat.size > MAX_READ_BYTES) {
    throw new Error(
      `File '${input.path}' is ${stat.size} bytes, exceeding the ${MAX_READ_BYTES}-byte MVP read limit.`
    );
  }
  const content = await fs.readFile(resolvedPath, "utf8");
  return {
    path: path.relative(sandboxRoot, resolvedPath),
    sizeBytes: stat.size,
    content,
  };
}

export async function executeFsWriteFile(
  _input: FsWriteFileInput,
  resolvedPath: string,
  sandboxRoot: string,
  content: string
): Promise<{ path: string; bytesWritten: number }> {
  const parentDir = path.dirname(resolvedPath);
  await fs.mkdir(parentDir, { recursive: true });

  // Re-verify the real parent directory right after mkdir to defend against symlink races
  const recheck = await resolveAndValidatePath(resolvedPath, sandboxRoot, {
    allowRoot: false,
    followLeafSymlink: true,
  });
  if (!recheck.ok) {
    throw new Error(recheck.reason);
  }

  const buf = Buffer.from(content, "utf8");
  await fs.writeFile(recheck.resolvedPath, buf);
  return {
    path: path.relative(sandboxRoot, recheck.resolvedPath),
    bytesWritten: buf.byteLength,
  };
}

export async function executeFsDeleteFile(
  input: FsDeleteFileInput,
  resolvedPath: string,
  sandboxRoot: string
): Promise<{ deletedPath: string }> {
  // Use lstat so we do not follow a leaf symlink out of the sandbox
  const lstat = await fs.lstat(resolvedPath);
  if (lstat.isDirectory()) {
    throw new Error(
      `'${input.path}' is a directory. MVP fs_delete_file only deletes single files.`
    );
  }
  if (!lstat.isFile() && !lstat.isSymbolicLink()) {
    throw new Error(`'${input.path}' is not a deletable file.`);
  }

  await fs.unlink(resolvedPath);
  return {
    deletedPath: path.relative(sandboxRoot, resolvedPath),
  };
}

export async function runValidatedFsTool(
  toolName: RegisteredToolName,
  validatedParams: Record<string, unknown>,
  resolvedPath: string,
  sandboxRoot: string
): Promise<unknown> {
  switch (toolName) {
    case "fs_list_dir":
      return executeFsListDir(
        validatedParams as unknown as FsListDirInput,
        resolvedPath,
        sandboxRoot
      );
    case "fs_read_file":
      return executeFsReadFile(
        validatedParams as unknown as FsReadFileInput,
        resolvedPath,
        sandboxRoot
      );
    case "fs_write_file": {
      const input = validatedParams as unknown as FsWriteFileInput;
      return executeFsWriteFile(input, resolvedPath, sandboxRoot, input.content);
    }
    case "fs_delete_file":
      return executeFsDeleteFile(
        validatedParams as unknown as FsDeleteFileInput,
        resolvedPath,
        sandboxRoot
      );
  }
}
