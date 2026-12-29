package com.example.orion.engine

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

/**
 * Scoped, zero-broad-permission file operations controller.
 *
 * Authorized roots ONLY:
 * 1. App-private workspace sandbox: `<filesDir>/orion_workspace`
 * 2. User-granted persisted SAF tree URIs (`contentResolver.persistedUriPermissions`)
 *
 * Never requests READ_EXTERNAL_STORAGE, READ_MEDIA_*, or MANAGE_EXTERNAL_STORAGE.
 * Blocks path traversal (`..`), symlinks escaping the root, and oversized reads.
 */
class FileOperationController(
    context: Context,
    private val sandboxRootOverride: File? = null,
) {
    private val appContext = context.applicationContext

    val sandboxRoot: File
        get() = (sandboxRootOverride ?: File(appContext.filesDir, "orion_workspace")).apply {
            if (!exists()) mkdirs()
        }

    fun listAuthorizedRoots(): List<Map<String, String>> {
        val sandboxEntry = mapOf(
            "type" to "sandbox",
            "label" to "Orion Workspace",
            "path" to "",
            "writable" to "true",
        )
        val safEntries = runCatching {
            appContext.contentResolver.persistedUriPermissions.mapNotNull { perm ->
                if (!perm.isReadPermission) return@mapNotNull null
                mapOf(
                    "type" to "saf",
                    "label" to (perm.uri.lastPathSegment ?: "Shared Folder"),
                    "path" to perm.uri.toString(),
                    "writable" to perm.isWritePermission.toString(),
                )
            }
        }.getOrDefault(emptyList())
        return listOf(sandboxEntry) + safEntries
    }

    fun listFiles(relativePathOrUri: String = ""): ExecutionResult {
        val target = relativePathOrUri.trim()
        if (target.startsWith("content://")) {
            return listSafDirectory(target)
        }
        val dir = resolveSafeSandboxFile(target) ?: return pathTraversalDenied("file.list", target)
        if (!dir.exists() || !dir.isDirectory) {
            return ExecutionResult(
                commandId = "file_list",
                tool = "file.list",
                status = ExecutionStatus.ERROR,
                summary = "Directory does not exist in authorized workspace: '$target'.",
                errorCode = "DIR_NOT_FOUND",
                tier = ToolRiskTier.T0_READ_ONLY,
            )
        }
        val children = dir.listFiles().orEmpty().sortedBy { it.name.lowercase() }
        val items = children.take(200).map { f ->
            mapOf(
                "name" to f.name,
                "path" to f.relativeTo(sandboxRoot).path,
                "is_directory" to f.isDirectory.toString(),
                "size_bytes" to if (f.isDirectory) "0" else f.length().toString(),
                "last_modified_ms" to f.lastModified().toString(),
            )
        }
        return ExecutionResult(
            commandId = "file_list",
            tool = "file.list",
            status = ExecutionStatus.SUCCESS,
            summary = "Listed ${items.size} item(s) in '${target.ifBlank { "/" }}'.",
            data = mapOf("root" to "sandbox", "count" to items.size.toString()),
            items = items,
            tier = ToolRiskTier.T0_READ_ONLY,
        )
    }

    fun readFile(relativePathOrUri: String, maxBytes: Int = MAX_READ_BYTES): ExecutionResult {
        val clampedMax = maxBytes.coerceIn(1, MAX_READ_BYTES)
        val target = relativePathOrUri.trim()
        if (target.isBlank()) return invalidArg("file.read", "Missing file path or authorized URI.")

        if (target.startsWith("content://")) {
            val uri = Uri.parse(target)
            if (!isUriAuthorized(uri, requireWrite = false)) {
                return ExecutionResult(
                    commandId = "file_read",
                    tool = "file.read",
                    status = ExecutionStatus.DENIED_POLICY,
                    summary = "URI is not within a user-granted SAF directory permission.",
                    errorCode = "URI_NOT_AUTHORIZED",
                    tier = ToolRiskTier.T0_READ_ONLY,
                )
            }
            return runCatching {
                val bytes = appContext.contentResolver.openInputStream(uri)?.use { stream ->
                    stream.readBytesBounded(clampedMax)
                } ?: return ExecutionResult(
                    commandId = "file_read",
                    tool = "file.read",
                    status = ExecutionStatus.ERROR,
                    summary = "Could not open stream for URI.",
                    errorCode = "STREAM_UNAVAILABLE",
                    tier = ToolRiskTier.T0_READ_ONLY,
                )
                ExecutionResult(
                    commandId = "file_read",
                    tool = "file.read",
                    status = ExecutionStatus.SUCCESS,
                    summary = "Read ${bytes.size} byte(s) from authorized document.",
                    data = mapOf(
                        "uri" to target,
                        "size_bytes" to bytes.size.toString(),
                        "content" to bytes.toString(Charsets.UTF_8),
                    ),
                    tier = ToolRiskTier.T0_READ_ONLY,
                )
            }.getOrElse { err ->
                ExecutionResult(
                    commandId = "file_read",
                    tool = "file.read",
                    status = ExecutionStatus.ERROR,
                    summary = "Failed to read URI: ${err.localizedMessage ?: "Read error"}",
                    errorCode = "READ_FAILED",
                    tier = ToolRiskTier.T0_READ_ONLY,
                )
            }
        }

        val file = resolveSafeSandboxFile(target) ?: return pathTraversalDenied("file.read", target)
        if (!file.exists() || !file.isFile) {
            return ExecutionResult(
                commandId = "file_read",
                tool = "file.read",
                status = ExecutionStatus.ERROR,
                summary = "File not found in authorized workspace: '$target'.",
                errorCode = "FILE_NOT_FOUND",
                tier = ToolRiskTier.T0_READ_ONLY,
            )
        }
        return runCatching {
            val bytes = FileInputStream(file).use { it.readBytesBounded(clampedMax) }
            ExecutionResult(
                commandId = "file_read",
                tool = "file.read",
                status = ExecutionStatus.SUCCESS,
                summary = "Read ${bytes.size} byte(s) from '$target'.",
                data = mapOf(
                    "path" to file.relativeTo(sandboxRoot).path,
                    "size_bytes" to bytes.size.toString(),
                    "content" to bytes.toString(Charsets.UTF_8),
                    "truncated" to (file.length() > clampedMax).toString(),
                ),
                tier = ToolRiskTier.T0_READ_ONLY,
            )
        }.getOrElse { err ->
            ExecutionResult(
                commandId = "file_read",
                tool = "file.read",
                status = ExecutionStatus.ERROR,
                summary = "Failed to read '$target': ${err.localizedMessage ?: "IO error"}",
                errorCode = "READ_FAILED",
                tier = ToolRiskTier.T0_READ_ONLY,
            )
        }
    }

    fun createFile(
        directory: String = "",
        fileName: String,
        content: String = "",
        mimeType: String = "text/plain",
    ): ExecutionResult {
        val cleanName = fileName.trim()
        if (cleanName.isBlank() ||
            cleanName.contains('/') ||
            cleanName.contains('\\') ||
            cleanName.contains("..") ||
            cleanName.any { it.code < 0x20 || it == '\u007f' }
        ) {
            return invalidArg("file.create", "Invalid file name '$fileName'.")
        }
        if (content.toByteArray(Charsets.UTF_8).size > MAX_WRITE_BYTES) {
            return invalidArg("file.create", "Content exceeds ${MAX_WRITE_BYTES / 1024} KB limit.")
        }

        if (directory.trim().startsWith("content://")) {
            val treeUri = Uri.parse(directory.trim())
            if (!isUriAuthorized(treeUri, requireWrite = true)) {
                return ExecutionResult(
                    commandId = "file_create",
                    tool = "file.create",
                    status = ExecutionStatus.DENIED_POLICY,
                    summary = "No persisted write permission for SAF directory.",
                    errorCode = "URI_NOT_WRITABLE",
                    tier = ToolRiskTier.T1_STANDARD,
                )
            }
            return runCatching {
                val parentDocUri = DocumentsContract.buildDocumentUriUsingTree(
                    treeUri,
                    DocumentsContract.getTreeDocumentId(treeUri)
                )
                val created = DocumentsContract.createDocument(
                    appContext.contentResolver,
                    parentDocUri,
                    mimeType.ifBlank { "text/plain" },
                    cleanName
                ) ?: return ExecutionResult(
                    commandId = "file_create",
                    tool = "file.create",
                    status = ExecutionStatus.ERROR,
                    summary = "SAF provider declined creating '$cleanName'.",
                    errorCode = "CREATE_FAILED",
                    tier = ToolRiskTier.T1_STANDARD,
                )
                appContext.contentResolver.openOutputStream(created)?.use { out ->
                    out.write(content.toByteArray(Charsets.UTF_8))
                }
                ExecutionResult(
                    commandId = "file_create",
                    tool = "file.create",
                    status = ExecutionStatus.SUCCESS,
                    summary = "Created '$cleanName' in authorized SAF folder.",
                    data = mapOf("uri" to created.toString(), "name" to cleanName),
                    tier = ToolRiskTier.T1_STANDARD,
                )
            }.getOrElse { err ->
                ExecutionResult(
                    commandId = "file_create",
                    tool = "file.create",
                    status = ExecutionStatus.ERROR,
                    summary = "Failed creating SAF file: ${err.localizedMessage ?: "IO error"}",
                    errorCode = "CREATE_FAILED",
                    tier = ToolRiskTier.T1_STANDARD,
                )
            }
        }

        val dir = resolveSafeSandboxFile(directory) ?: return pathTraversalDenied("file.create", directory)
        if (!dir.exists()) dir.mkdirs()
        val destFile = resolveSafeSandboxFile(
            if (directory.isBlank()) cleanName else "$directory/$cleanName"
        ) ?: return pathTraversalDenied("file.create", cleanName)

        return runCatching {
            FileOutputStream(destFile).use { out ->
                out.write(content.toByteArray(Charsets.UTF_8))
            }
            ExecutionResult(
                commandId = "file_create",
                tool = "file.create",
                status = ExecutionStatus.SUCCESS,
                summary = "Created file '${destFile.relativeTo(sandboxRoot).path}' (${destFile.length()} bytes).",
                data = mapOf(
                    "path" to destFile.relativeTo(sandboxRoot).path,
                    "size_bytes" to destFile.length().toString(),
                ),
                tier = ToolRiskTier.T1_STANDARD,
            )
        }.getOrElse { err ->
            ExecutionResult(
                commandId = "file_create",
                tool = "file.create",
                status = ExecutionStatus.ERROR,
                summary = "Failed creating '$cleanName': ${err.localizedMessage ?: "IO error"}",
                errorCode = "CREATE_FAILED",
                tier = ToolRiskTier.T1_STANDARD,
            )
        }
    }

    fun copyFile(sourcePath: String, destinationPath: String): ExecutionResult {
        val src = resolveSafeSandboxFile(sourcePath) ?: return pathTraversalDenied("file.copy", sourcePath)
        val dst = resolveSafeSandboxFile(destinationPath) ?: return pathTraversalDenied("file.copy", destinationPath)
        if (!src.exists() || !src.isFile) {
            return ExecutionResult(
                commandId = "file_copy",
                tool = "file.copy",
                status = ExecutionStatus.ERROR,
                summary = "Source file not found in authorized workspace: '$sourcePath'.",
                errorCode = "SOURCE_NOT_FOUND",
                tier = ToolRiskTier.T1_STANDARD,
            )
        }
        return runCatching {
            dst.parentFile?.let { if (!it.exists()) it.mkdirs() }
            src.copyTo(dst, overwrite = true)
            ExecutionResult(
                commandId = "file_copy",
                tool = "file.copy",
                status = ExecutionStatus.SUCCESS,
                summary = "Copied '${src.relativeTo(sandboxRoot).path}' → '${dst.relativeTo(sandboxRoot).path}'.",
                data = mapOf(
                    "source" to src.relativeTo(sandboxRoot).path,
                    "destination" to dst.relativeTo(sandboxRoot).path,
                    "size_bytes" to dst.length().toString(),
                ),
                tier = ToolRiskTier.T1_STANDARD,
            )
        }.getOrElse { err ->
            ExecutionResult(
                commandId = "file_copy",
                tool = "file.copy",
                status = ExecutionStatus.ERROR,
                summary = "Failed to copy file: ${err.localizedMessage ?: "IO error"}",
                errorCode = "COPY_FAILED",
                tier = ToolRiskTier.T1_STANDARD,
            )
        }
    }

    fun moveFile(sourcePath: String, destinationPath: String): ExecutionResult {
        val src = resolveSafeSandboxFile(sourcePath) ?: return pathTraversalDenied("file.move", sourcePath)
        val dst = resolveSafeSandboxFile(destinationPath) ?: return pathTraversalDenied("file.move", destinationPath)
        if (!src.exists() || !src.isFile) {
            return ExecutionResult(
                commandId = "file_move",
                tool = "file.move",
                status = ExecutionStatus.ERROR,
                summary = "Source file not found in authorized workspace: '$sourcePath'.",
                errorCode = "SOURCE_NOT_FOUND",
                tier = ToolRiskTier.T2_CONFIRM_REQUIRED,
            )
        }
        return runCatching {
            dst.parentFile?.let { if (!it.exists()) it.mkdirs() }
            val renamed = src.renameTo(dst)
            if (!renamed) {
                src.copyTo(dst, overwrite = true)
                src.delete()
            }
            ExecutionResult(
                commandId = "file_move",
                tool = "file.move",
                status = ExecutionStatus.SUCCESS,
                summary = "Moved '${src.relativeTo(sandboxRoot).path}' → '${dst.relativeTo(sandboxRoot).path}'.",
                data = mapOf(
                    "source" to sourcePath,
                    "destination" to dst.relativeTo(sandboxRoot).path,
                ),
                tier = ToolRiskTier.T2_CONFIRM_REQUIRED,
            )
        }.getOrElse { err ->
            ExecutionResult(
                commandId = "file_move",
                tool = "file.move",
                status = ExecutionStatus.ERROR,
                summary = "Failed to move file: ${err.localizedMessage ?: "IO error"}",
                errorCode = "MOVE_FAILED",
                tier = ToolRiskTier.T2_CONFIRM_REQUIRED,
            )
        }
    }

    private fun listSafDirectory(rawTreeUri: String): ExecutionResult {
        val treeUri = Uri.parse(rawTreeUri)
        if (!isUriAuthorized(treeUri, requireWrite = false)) {
            return ExecutionResult(
                commandId = "file_list",
                tool = "file.list",
                status = ExecutionStatus.DENIED_POLICY,
                summary = "SAF folder URI is not authorized by user.",
                errorCode = "URI_NOT_AUTHORIZED",
                tier = ToolRiskTier.T0_READ_ONLY,
            )
        }
        return runCatching {
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(
                treeUri,
                DocumentsContract.getTreeDocumentId(treeUri)
            )
            val items = mutableListOf<Map<String, String>>()
            val projection = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_SIZE,
                DocumentsContract.Document.COLUMN_LAST_MODIFIED,
            )
            appContext.contentResolver.query(childrenUri, projection, null, null, null)?.use { c ->
                while (c.moveToNext() && items.size < 200) {
                    val docId = c.getString(0).orEmpty()
                    val name = c.getString(1).orEmpty()
                    val mime = c.getString(2).orEmpty()
                    val size = c.getLong(3)
                    val modified = c.getLong(4)
                    val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                    items.add(
                        mapOf(
                            "name" to name,
                            "uri" to docUri.toString(),
                            "mime_type" to mime,
                            "is_directory" to (mime == DocumentsContract.Document.MIME_TYPE_DIR).toString(),
                            "size_bytes" to size.toString(),
                            "last_modified_ms" to modified.toString(),
                        )
                    )
                }
            }
            ExecutionResult(
                commandId = "file_list",
                tool = "file.list",
                status = ExecutionStatus.SUCCESS,
                summary = "Listed ${items.size} item(s) in authorized SAF folder.",
                data = mapOf("root" to "saf", "count" to items.size.toString()),
                items = items,
                tier = ToolRiskTier.T0_READ_ONLY,
            )
        }.getOrElse { err ->
            ExecutionResult(
                commandId = "file_list",
                tool = "file.list",
                status = ExecutionStatus.ERROR,
                summary = "Failed listing SAF folder: ${err.localizedMessage ?: "Query error"}",
                errorCode = "SAF_LIST_FAILED",
                tier = ToolRiskTier.T0_READ_ONLY,
            )
        }
    }

    private fun resolveSafeSandboxFile(relativePath: String): File? {
        val cleaned = relativePath.trim().trimStart('/', '\\')
        if (cleaned.contains("..") || cleaned.any { it == '\u0000' || it == '\r' || it == '\n' }) return null
        val rootCanonical = runCatching { sandboxRoot.canonicalFile }.getOrNull() ?: return null
        val candidate = if (cleaned.isEmpty()) rootCanonical else File(rootCanonical, cleaned)
        val candidateCanonical = runCatching { candidate.canonicalFile }.getOrNull() ?: return null
        return if (candidateCanonical == rootCanonical ||
            candidateCanonical.path.startsWith(rootCanonical.path + File.separator)
        ) {
            candidateCanonical
        } else {
            null
        }
    }

    private fun isUriAuthorized(uri: Uri, requireWrite: Boolean): Boolean {
        val uriStr = uri.toString()
        val persisted = runCatching { appContext.contentResolver.persistedUriPermissions }.getOrDefault(emptyList())
        val requestedTreeId = runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull()
        return persisted.any { perm ->
            val hasPermission = if (requireWrite) perm.isWritePermission else perm.isReadPermission
            if (!hasPermission) return@any false
            if (uriStr == perm.uri.toString()) return@any true
            val permTreeId = runCatching { DocumentsContract.getTreeDocumentId(perm.uri) }.getOrNull()
            uri.authority == perm.uri.authority &&
                requestedTreeId != null &&
                permTreeId != null &&
                requestedTreeId == permTreeId
        }
    }

    private fun java.io.InputStream.readBytesBounded(limit: Int): ByteArray {
        val buffer = ByteArray(4096)
        val out = java.io.ByteArrayOutputStream()
        var total = 0
        while (total < limit) {
            val remaining = limit - total
            val read = read(buffer, 0, minOf(buffer.size, remaining))
            if (read <= 0) break
            out.write(buffer, 0, read)
            total += read
        }
        return out.toByteArray()
    }

    private fun pathTraversalDenied(tool: String, raw: String) = ExecutionResult(
        commandId = "file_block",
        tool = tool,
        status = ExecutionStatus.DENIED_POLICY,
        summary = "Blocked access outside authorized Orion workspace: '$raw'.",
        errorCode = "PATH_TRAVERSAL_BLOCKED",
        tier = ToolRiskTier.T0_READ_ONLY,
    )

    private fun invalidArg(tool: String, reason: String) = ExecutionResult(
        commandId = "file_err",
        tool = tool,
        status = ExecutionStatus.ERROR,
        summary = reason,
        errorCode = "INVALID_ARGUMENTS",
        tier = ToolRiskTier.T1_STANDARD,
    )

    companion object {
        const val MAX_READ_BYTES = 256 * 1024
        const val MAX_WRITE_BYTES = 512 * 1024
    }
}
