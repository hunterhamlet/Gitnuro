package com.jetpackduba.gitnuro.domain.usecases

import com.jetpackduba.gitnuro.domain.UseCaseExecutor
import com.jetpackduba.gitnuro.domain.errors.Either
import com.jetpackduba.gitnuro.domain.errors.StashChangesError
import com.jetpackduba.gitnuro.domain.errors.bind
import com.jetpackduba.gitnuro.domain.extensions.nullIfEmpty
import com.jetpackduba.gitnuro.domain.interfaces.IStageUntrackedFileGitAction
import com.jetpackduba.gitnuro.domain.interfaces.IStashChangesGitAction
import com.jetpackduba.gitnuro.domain.interfaces.IStashStagedGitAction
import com.jetpackduba.gitnuro.domain.models.TaskType
import javax.inject.Inject

/**
 * Default stash of the fork: if there are staged changes only those are stashed (the rest is kept), otherwise
 * every change is stashed, including untracked files.
 */
class StashStagedOrAllUseCase @Inject constructor(
    private val stashStagedGitAction: IStashStagedGitAction,
    private val stageUntrackedFileGitAction: IStageUntrackedFileGitAction,
    private val stashChangesGitAction: IStashChangesGitAction,
    private val useCaseExecutor: UseCaseExecutor,
) {
    operator fun invoke(message: String?) = useCaseExecutor.executeLaunch(
        taskType = TaskType.Stash,
        dataToRefresh = arrayOf(DataToRefresh.STATUS, DataToRefresh.STASHES, DataToRefresh.LOG),
    ) { repositoryPath ->
        val result = stashStagedGitAction(repositoryPath, message?.nullIfEmpty)

        if (result is Either.Err && result.error == StashChangesError.NoDataToStash) {
            stageUntrackedFileGitAction(repositoryPath).bind()
            stashChangesGitAction(repositoryPath, message?.nullIfEmpty)
        } else {
            result
        }
    }
}
