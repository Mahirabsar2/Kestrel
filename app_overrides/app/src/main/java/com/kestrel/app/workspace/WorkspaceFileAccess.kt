package com.kestrel.app.workspace

import android.content.Context
import androidx.documentfile.provider.DocumentFile
import java.io.File
import java.io.ByteArrayOutputStream
import java.security.MessageDigest

data class WorkspaceFileEntry(
    val path: String,
    val name: String,
    val isDirectory: Boolean,
    val size: Long,
    val modifiedAt: Long
)

class WorkspaceFileAccess(
    private val context: Context,
    private val workspace: WorkspaceRecord,
    private val maxFileBytes: Long = 2L * 1024 * 1024
) {
    private val sandboxRoot: File? = if (workspace.isSandbox) File(context.filesDir, "workspaces/${workspace.id}").canonicalFile else null
    private val documentRoot: DocumentFile? = if (workspace.isSandbox) null else
        workspace.treeUri?.let { DocumentFile.fromTreeUri(context, android.net.Uri.parse(it)) }

    fun safeRelativePath(path: String, allowRoot: Boolean = false): String {
        val normalized = path.replace('\\', '/').trim()
        if (normalized.isBlank()) {
            if (allowRoot) return ""
            throw IllegalArgumentException("Enter a workspace-relative file path.")
        }
        if (normalized.startsWith('/') || Regex("^[A-Za-z]:").containsMatchIn(normalized)) {
            throw IllegalArgumentException("Absolute paths are not allowed. Use a path relative to the workspace root.")
        }
        val parts = normalized.split('/')
        if (parts.any { it.isBlank() || it == "." || it == ".." }) {
            throw IllegalArgumentException("This path is not safe. Remove empty, '.' or '..' path segments.")
        }
        return parts.joinToString("/")
    }

    fun isIgnored(path: String, size: Long = 0L): Boolean {
        val normalized = path.replace('\\', '/')
        val builtins = listOf(".git", "node_modules", "build", "dist", ".gradle")
        if (normalized.split('/').any { it in builtins }) return true
        if (size > maxFileBytes) return true
        val rules = listOf(".gitignore", ".kestrelignore").flatMap { fileName ->
            runCatching { readRaw(fileName).lineSequence().toList() }.getOrDefault(emptyList())
        }.map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }
        return rules.any { matchesIgnoreRule(normalized, it) }
    }

    fun listDir(path: String = ""): List<WorkspaceFileEntry> {
        val safe = safeRelativePath(path, allowRoot = true)
        val directory = resolve(safe, createParents = false)
            ?: throw IllegalArgumentException("The folder '$safe' does not exist in this workspace.")
        if (!isDirectory(directory)) throw IllegalArgumentException("'$safe' is not a folder.")
        val parent = safe
        return children(directory).mapNotNull { child ->
            val childPath = listOf(parent, child.name).filter { it.isNotBlank() }.joinToString("/")
            if (isIgnored(childPath, child.length)) return@mapNotNull null
            WorkspaceFileEntry(
                path = childPath,
                name = child.name,
                isDirectory = child.isDirectory,
                size = child.length,
                modifiedAt = child.lastModified
            )
        }.sortedWith(compareByDescending<WorkspaceFileEntry> { it.isDirectory }.thenBy { it.name.lowercase() })
    }

    fun readFile(path: String): String {
        val safe = safeRelativePath(path)
        val file = resolve(safe) ?: throw IllegalArgumentException("The file '$safe' was not found in this workspace.")
        if (isDirectory(file)) throw IllegalArgumentException("'$safe' is a folder, not a file.")
        if (fileSize(file) > maxFileBytes) throw IllegalArgumentException("This file is larger than the 2 MB default limit. Raise the limit in workspace settings before reading it.")
        val bytes = readBytes(safe)
        if (bytes.any { it == 0.toByte() }) throw IllegalArgumentException("This file appears to be binary, so Kestrel will not treat it as plain text.")
        return bytes.toString(Charsets.UTF_8)
    }

    fun writeFile(path: String, content: String) {
        val safe = safeRelativePath(path)
        val bytes = content.toByteArray(Charsets.UTF_8)
        require(bytes.size <= maxFileBytes) { "The new file is larger than the 2 MB default limit." }
        val target = resolve(safe, createParents = true, createFile = true)
            ?: throw IllegalStateException("Kestrel could not create '$safe'. Check workspace write permission.")
        writeBytes(safe, bytes)
    }

    fun deleteFile(path: String) {
        val safe = safeRelativePath(path)
        val target = resolve(safe)
            ?: throw IllegalArgumentException("The file '$safe' does not exist.")
        require(!isDirectory(target)) { "Kestrel only removes files through undo; folders are not deleted." }
        val deleted = when (target) {
            is File -> target.delete()
            is DocumentFile -> target.delete()
            else -> false
        }
        if (!deleted) throw IllegalStateException("Kestrel could not remove '$safe'. Check workspace write permission.")
    }

    fun editFile(path: String, oldText: String, newText: String) {
        require(oldText.isNotEmpty()) { "The exact text to replace cannot be empty." }
        val current = readFile(path)
        val occurrences = Regex(Regex.escape(oldText)).findAll(current).count()
        require(occurrences == 1) {
            if (occurrences == 0) "The exact text was not found. Read the file again before editing."
            else "The exact text occurs more than once. Provide a longer unique section."
        }
        writeFile(path, current.replaceFirst(oldText, newText))
    }

    fun glob(pattern: String, basePath: String = ""): List<String> {
        require(pattern.isNotBlank()) { "Enter a glob pattern." }
        val base = safeRelativePath(basePath, allowRoot = true)
        val regex = globRegex(pattern)
        return walk(base).filter { !it.isDirectory && regex.matches(it.path.removePrefix(if (base.isBlank()) "" else "$base/")) }
            .map { it.path }.take(500)
    }

    fun grep(query: String, basePath: String = ""): List<String> {
        require(query.isNotBlank()) { "Enter text to search for." }
        val safeBase = safeRelativePath(basePath, allowRoot = true)
        val output = mutableListOf<String>()
        walk(safeBase).filter { !it.isDirectory && it.size <= maxFileBytes }.forEach { item ->
            if (output.size >= 500) return@forEach
            val content = runCatching { readFile(item.path) }.getOrNull() ?: return@forEach
            content.lineSequence().forEachIndexed { index, line ->
                if (line.contains(query, ignoreCase = true) && output.size < 500) {
                    output += "${item.path}:${index + 1}: ${line.take(400)}"
                }
            }
        }
        return output
    }

    fun fileInfo(path: String): WorkspaceFileEntry {
        val safe = safeRelativePath(path)
        val file = resolve(safe) ?: throw IllegalArgumentException("The path '$safe' was not found.")
        return WorkspaceFileEntry(safe, fileName(file), isDirectory(file), fileSize(file), fileModified(file))
    }

    fun sha256(path: String): String =
        MessageDigest.getInstance("SHA-256").digest(readBytes(safeRelativePath(path)))
            .joinToString("") { "%02x".format(it) }

    fun walk(basePath: String = ""): List<WorkspaceFileEntry> {
        val safeBase = safeRelativePath(basePath, allowRoot = true)
        val base = resolve(safeBase) ?: rootDocument()
            ?: throw IllegalStateException("The selected workspace folder is unavailable. Reconnect it in Workspace settings.")
        if (!isDirectory(base)) throw IllegalArgumentException("'$safeBase' is not a folder.")
        val output = mutableListOf<WorkspaceFileEntry>()
        fun visit(dir: DocumentFile, relative: String) {
            if (output.size >= 5000) return
            children(dir).forEach { child ->
                val childPath = listOf(relative, child.name).filter { it.isNotBlank() }.joinToString("/")
                if (isIgnored(childPath, child.length)) return@forEach
                val entry = WorkspaceFileEntry(childPath, child.name, child.isDirectory, child.length, child.lastModified)
                output += entry
                val childDocument = child.reference as? DocumentFile
                if (child.isDirectory && childDocument != null && output.size < 5000) visit(childDocument, childPath)
            }
        }
        if (base is DocumentFile) visit(base, safeBase)
        else {
            val fileBase = base as? File ?: throw IllegalStateException("Workspace root could not be read.")
            fun visitFile(dir: File, relative: String) {
                dir.listFiles()?.forEach { child ->
                    if (output.size >= 5000) return
                    val childPath = listOf(relative, child.name).filter { it.isNotBlank() }.joinToString("/")
                    val canonical = child.canonicalFile
                    if (!insideSandbox(canonical) || isIgnored(childPath, child.length())) return@forEach
                    val entry = WorkspaceFileEntry(childPath, child.name, child.isDirectory, child.length(), child.lastModified())
                    output += entry
                    if (child.isDirectory && output.size < 5000) visitFile(child, childPath)
                }
            }
            visitFile(fileBase, safeBase)
        }
        return output
    }

    private fun matchesIgnoreRule(path: String, rawRule: String): Boolean {
        val rule = rawRule.removePrefix("/").trimEnd('/')
        if (rule.isBlank()) return false
        val pattern = if (rule.contains('/')) rule else "**/$rule"
        return runCatching { globRegex(pattern).matches(path) || path.split('/').any { globRegex(rule).matches(it) } }.getOrDefault(false)
    }

    private fun globRegex(pattern: String): Regex {
        val out = StringBuilder("^")
        var i = 0
        while (i < pattern.length) {
            when (val ch = pattern[i]) {
                '*' -> {
                    if (i + 1 < pattern.length && pattern[i + 1] == '*') {
                        out.append(".*")
                        i++
                    } else out.append("[^/]*")
                }
                '?' -> out.append("[^/]")
                else -> out.append(Regex.escape(ch.toString()))
            }
            i++
        }
        out.append("$")
        return Regex(out.toString(), RegexOption.IGNORE_CASE)
    }

    private fun readRaw(path: String): String {
        val safe = safeRelativePath(path)
        return readBytes(safe).toString(Charsets.UTF_8)
    }

    private fun readBytes(path: String): ByteArray {
        val file = resolve(path) ?: throw IllegalArgumentException("The file '$path' does not exist.")
        if (fileSize(file) > maxFileBytes) throw IllegalArgumentException("The file exceeds the configured size limit.")
        return when (file) {
            is File -> file.readBytes()
            is DocumentFile -> {
                val uri = file.uri
                context.contentResolver.openInputStream(uri)?.use { input ->
                    val output = ByteArrayOutputStream()
                    val buffer = ByteArray(8192)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                        if (output.size() > maxFileBytes) throw IllegalArgumentException("The file exceeds the configured size limit.")
                    }
                    output.toByteArray()
                } ?: throw IllegalStateException("Android could not open this file. Reconnect the workspace and try again.")
            }
            else -> throw IllegalStateException("Unsupported workspace file.")
        }
    }

    private fun writeBytes(path: String, bytes: ByteArray) {
        val file = resolve(path, createParents = true, createFile = true)
            ?: throw IllegalArgumentException("Kestrel could not create '$path'. Check workspace write access.")
        when (file) {
            is File -> file.writeBytes(bytes)
            is DocumentFile -> {
                context.contentResolver.openOutputStream(file.uri, "wt")?.use { it.write(bytes) }
                    ?: throw IllegalStateException("Android could not write this file. Check the workspace permission.")
            }
        }
    }

    private fun resolve(path: String, createParents: Boolean = false, createFile: Boolean = false): Any? {
        if (path.isBlank()) return rootDocument() ?: sandboxRoot
        val safe = safeRelativePath(path)
        val rootFile = sandboxRoot
        if (rootFile != null) {
            val candidate = File(rootFile, safe).canonicalFile
            if (!insideSandbox(candidate)) throw IllegalArgumentException("This path leaves the workspace root and was blocked.")
            if (createParents && !candidate.parentFile.exists() && !candidate.parentFile.mkdirs()) {
                throw IllegalStateException("Kestrel could not create the parent folder for '$safe'.")
            }
            if (createFile && !candidate.exists() && !candidate.createNewFile()) {
                throw IllegalStateException("Kestrel could not create '$safe'.")
            }
            return candidate.takeIf { it.exists() }
        }
        var current = rootDocument() ?: throw IllegalStateException("The workspace folder permission was lost. Reconnect the workspace.")
        val pieces = safe.split('/')
        pieces.forEachIndexed { index, piece ->
            var child = current.findFile(piece)
            val isLast = index == pieces.lastIndex
            if (child == null && createParents && !isLast) child = current.createDirectory(piece)
            if (child == null && isLast && createFile) child = current.createFile("application/octet-stream", piece)
            if (child == null) return null
            current = child
        }
        return current
    }

    private fun insideSandbox(candidate: File): Boolean {
        val root = sandboxRoot ?: return false
        return candidate.canonicalFile.toPath().startsWith(root.canonicalFile.toPath())
    }

    private fun rootDocument(): DocumentFile? = documentRoot

    private fun isDirectory(target: Any): Boolean = when (target) {
        is File -> target.isDirectory
        is DocumentFile -> target.isDirectory
        else -> false
    }

    private fun fileSize(target: Any): Long = when (target) {
        is File -> target.length()
        is DocumentFile -> target.length()
        else -> 0L
    }

    private fun fileName(target: Any): String = when (target) {
        is File -> target.name
        is DocumentFile -> target.name.orEmpty()
        else -> ""
    }

    private fun fileModified(target: Any): Long = when (target) {
        is File -> target.lastModified()
        is DocumentFile -> target.lastModified()
        else -> 0L
    }

    private fun children(directory: Any): List<AnyChild> = when (directory) {
        is File -> directory.listFiles()?.map { AnyChild(it.name, it.isDirectory, it.length(), it.lastModified(), it) } ?: emptyList()
        is DocumentFile -> directory.listFiles().mapNotNull { child ->
            val name = child.name ?: return@mapNotNull null
            AnyChild(name, child.isDirectory, child.length(), child.lastModified(), child)
        }
        else -> emptyList()
    }

    private data class AnyChild(
        val name: String,
        val isDirectory: Boolean,
        val length: Long,
        val lastModified: Long,
        val reference: Any
    )
}
