package com.kestrel.app.workspace

import java.io.File

object WorkspacePathPolicy {
    fun relative(path: String, allowRoot: Boolean = false): String {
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

    fun isInside(root: File, candidate: File): Boolean {
        val canonicalRoot = root.canonicalFile.toPath()
        val canonicalCandidate = candidate.canonicalFile.toPath()
        return canonicalCandidate.startsWith(canonicalRoot)
    }

    fun matchesIgnoreRule(path: String, rawRule: String): Boolean {
        val normalizedPath = path.replace('\\', '/').trimStart('/')
        val rule = rawRule.removePrefix("/").trimEnd('/')
        if (rule.isBlank()) return false
        val pattern = if (rule.contains('/')) rule else "**/$rule"
        return globRegex(pattern).matches(normalizedPath) ||
            normalizedPath.split('/').any { globRegex(rule).matches(it) }
    }

    fun globRegex(pattern: String): Regex {
        val out = StringBuilder("^")
        var index = 0
        while (index < pattern.length) {
            when (val ch = pattern[index]) {
                '*' -> {
                    if (index + 1 < pattern.length && pattern[index + 1] == '*') {
                        out.append(".*")
                        index++
                    } else out.append("[^/]*")
                }
                '?' -> out.append("[^/]")
                else -> out.append(Regex.escape(ch.toString()))
            }
            index++
        }
        out.append("$")
        return Regex(out.toString(), RegexOption.IGNORE_CASE)
    }
}
