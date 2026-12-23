package com.jetpackduba.gitnuro.data.git.stash

import com.jetpackduba.gitnuro.data.git.JGit
import com.jetpackduba.gitnuro.domain.errors.StashChangesError
import com.jetpackduba.gitnuro.domain.errors.raiseError
import com.jetpackduba.gitnuro.domain.interfaces.IStashPathsGitAction
import javax.inject.Inject

class StashPathsGitAction @Inject constructor(
    private val jgit: JGit,
) : IStashPathsGitAction {
    override suspend operator fun invoke(
        repositoryPath: String,
        paths: List<String>,
        message: String?,
    ) = jgit.provide(repositoryPath) { git ->
        val commit = PathsStashCreateCommand(
            repository = git.repository,
            paths = paths,
            message = message,
        ).call()

        if (commit == null) {
            raiseError(StashChangesError.NoDataToStash)
        }
    }
}
