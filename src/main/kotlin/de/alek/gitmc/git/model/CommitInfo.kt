package de.alek.gitmc.git.model

import java.time.Instant

data class CommitInfo(
    val hash: String,                             // full SHA-1
    val shortHash: String,                        // first 7 chars
    val message: String,
    val author: String,
    val timestamp: Instant,
    val branchNames: List<String> = emptyList(),  // branches pointing at this commit
    val parentHashes: List<String> = emptyList()  // parent SHA-1s (needed for graph rendering)
)
