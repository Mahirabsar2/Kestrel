package com.kestrel.app.workspace

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files

class WorkspacePathPolicyTests {
    @Test fun acceptsRelativePathsAndNormalizesWindowsSeparators() {
        assertEquals("src/main/Main.kt", WorkspacePathPolicy.relative("src\\main\\Main.kt"))
        assertEquals("", WorkspacePathPolicy.relative("", allowRoot = true))
    }

    @Test fun rejectsAbsolutePathsAndTraversalSegments() {
        listOf(
            "/etc/passwd",
            "C:\\Users\\user\\secret.txt",
            "../secret.txt",
            "src/../../secret.txt",
            "src/./main.kt",
            "src//main.kt"
        ).forEach { path ->
            assertThrows(IllegalArgumentException::class.java) {
                WorkspacePathPolicy.relative(path)
            }
        }
    }

    @Test fun canonicalPathMustRemainInsideWorkspaceRoot() {
        val root = Files.createTempDirectory("kestrel-root").toFile()
        val child = File(root, "src/Main.kt")
        assertTrue(WorkspacePathPolicy.isInside(root, child))
        val outside = File(root.parentFile, "outside.txt")
        assertFalse(WorkspacePathPolicy.isInside(root, outside))
    }

    @Test fun ignoreRulesMatchFilesFoldersAndGlobs() {
        assertTrue(WorkspacePathPolicy.matchesIgnoreRule("src/build/cache.bin", "build"))
        assertTrue(WorkspacePathPolicy.matchesIgnoreRule("node_modules/pkg/index.js", "node_modules"))
        assertTrue(WorkspacePathPolicy.matchesIgnoreRule("src/generated/Model.kt", "src/generated/**"))
        assertTrue(WorkspacePathPolicy.matchesIgnoreRule("README.md", "*.md"))
        assertFalse(WorkspacePathPolicy.matchesIgnoreRule("src/Main.kt", "*.md"))
    }

    @Test fun globRegexSupportsRecursiveAndSingleSegmentWildcards() {
        assertTrue(WorkspacePathPolicy.globRegex("**/*.kt").matches("src/main/App.kt"))
        assertTrue(WorkspacePathPolicy.globRegex("src/*.kt").matches("src/App.kt"))
        assertFalse(WorkspacePathPolicy.globRegex("src/*.kt").matches("src/main/App.kt"))
    }
}
