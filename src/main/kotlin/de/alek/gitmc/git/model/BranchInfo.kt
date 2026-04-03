package de.alek.gitmc.git.model

data class BranchInfo(
    val name: String,
    val isCurrent: Boolean,
    val isRemote: Boolean,
    val tipCommitHash: String
)
