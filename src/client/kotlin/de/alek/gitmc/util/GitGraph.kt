package de.alek.gitmc.util

import de.alek.gitmc.git.model.CommitInfo

/**
 * Renders a list of commits (newest-first, topological order) into ASCII graph rows
 * for display in Minecraft chat.
 *
 * Algorithm:
 *  - Each "lane" tracks which commit hash it is heading toward (its expected next commit).
 *  - When a commit is found in a lane, that lane gets updated to the commit's first parent.
 *  - If multiple lanes target the same commit hash they converge; a `|/` row is emitted first.
 *  - Extra parents (merge commits) expand the lane list.
 */
object GitGraph {

    /** One rendered row — either a commit line (commit != null) or a pure connector. */
    data class Row(val prefix: String, val commit: CommitInfo? = null)

    fun render(commits: List<CommitInfo>): List<Row> {
        if (commits.isEmpty()) return emptyList()

        val rows = mutableListOf<Row>()
        // lanes[i] = hash this column is "heading toward". "" = free slot.
        val lanes = mutableListOf<String>()

        commits.forEachIndexed { idx, commit ->

            // ── 1. Find or allocate this commit's lane ─────────────────────────
            var lane = lanes.indexOf(commit.hash)
            if (lane < 0) {
                val free = lanes.indexOf("")
                lane = if (free >= 0) free else { lanes.add(""); lanes.lastIndex }
            }

            // ── 2. Find converging lanes (other lanes also waiting for this hash)
            val converging = lanes.indices.filter { it != lane && lanes[it] == commit.hash }

            // ── 3. Convergence connector row (before the * row) ────────────────
            if (converging.isNotEmpty()) {
                rows.add(Row(buildRow(lanes.size) { i ->
                    when {
                        i == lane                                   -> "|"
                        i in converging                            -> "/"
                        (lanes.getOrNull(i) ?: "").isNotEmpty()   -> "|"
                        else                                       -> " "
                    }
                }))
            }

            // ── 4. Commit row (* ) ─────────────────────────────────────────────
            val width = maxOf(lanes.size, lane + 1)
            rows.add(Row(buildRow(width) { i ->
                when {
                    i == lane                                                    -> "*"
                    (lanes.getOrNull(i) ?: "").isNotEmpty() && i !in converging -> "|"
                    else                                                         -> " "
                }
            }, commit))

            // ── 5. Update lane state ───────────────────────────────────────────
            val parents = commit.parentHashes
            lanes[lane] = parents.firstOrNull() ?: ""
            converging.forEach { lanes[it] = "" }
            parents.drop(1).forEach { extra ->
                val slot = lanes.indexOf("").takeIf { it >= 0 } ?: lanes.size.also { lanes.add("") }
                lanes[slot] = extra
            }
            while (lanes.isNotEmpty() && lanes.last().isEmpty()) lanes.removeLastOrNull()

            // ── 6. Vertical connector row (after the * row) ────────────────────
            if (idx < commits.size - 1 && lanes.isNotEmpty()) {
                val conn = buildRow(lanes.size) { i ->
                    if ((lanes.getOrNull(i) ?: "").isNotEmpty()) "|" else " "
                }
                if (conn.isNotBlank()) rows.add(Row(conn))
            }
        }

        return rows
    }

    // Each character gets one trailing space so columns stay aligned.
    private fun buildRow(width: Int, char: (Int) -> String): String =
        (0 until width).joinToString("") { "${char(it)} " }.trimEnd()
}
