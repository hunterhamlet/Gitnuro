package com.jetpackduba.gitnuro.data.git.stash

import com.jetpackduba.gitnuro.data.git.JGit
import com.jetpackduba.gitnuro.domain.errors.StashChangesError
import com.jetpackduba.gitnuro.domain.errors.raiseError
import com.jetpackduba.gitnuro.domain.interfaces.IStashStagedGitAction
import javax.inject.Inject

class StashStagedGitAction @Inject constructor(
    private val jgit: JGit,
) : IStashStagedGitAction {
    override suspend operator fun invoke(repositoryPath: String, message: String?) =
        jgit.provide(repositoryPath) { git ->
            val commit = try {
                StagedStashCreateCommand(git.repository, message).call()
            } catch (ex: StagedStashOverlapException) {
                raiseError(StashChangesError.StagedChangesOverlap(ex.paths))
            }

            if (commit == null) {
                raiseError(StashChangesError.NoDataToStash)
            }
        }
}
