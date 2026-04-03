package de.alek.gitmc.git.model

data class GitStatus(
    val currentBranch: String,
    val added: List<String>,
    val modified: List<String>,
    val deleted: List<String>,
    val untracked: List<String>,
    val isClean: Boolean
) {
    val totalChanges: Int get() = added.size + modified.size + deleted.size + untracked.size
}
