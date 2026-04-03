package de.alek.gitmc.advancement

/**
 * Placeholder criterion used while targeting modern Minecraft/Fabric versions
 * where the old criterion registration API no longer matches this codebase.
 * Trigger calls are intentionally no-ops so gameplay Git features can run.
 */
class GitActionCriterion(val id: String) {
    fun trigger(player: Any?) = Unit
}

object GitCriteria {
    val FIRST_COMMIT = GitActionCriterion("first_commit")
    val BRANCHING_OUT = GitActionCriterion("branching_out")
    val TIME_TRAVELER = GitActionCriterion("time_traveler")
    val PUSH_TO_THE_WORLD = GitActionCriterion("push_to_the_world")
    val SAFETY_NET = GitActionCriterion("safety_net")
    val REGION_RESTORE = GitActionCriterion("region_restore")
    val TAG_YOU_RE_IT = GitActionCriterion("tag_youre_it")
    val STASH_MASTER = GitActionCriterion("stash_master")

    fun registerAll() = Unit
}
