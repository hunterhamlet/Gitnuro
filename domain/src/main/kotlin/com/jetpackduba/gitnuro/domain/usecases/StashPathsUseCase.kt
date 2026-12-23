package com.jetpackduba.gitnuro.domain.usecases

import com.jetpackduba.gitnuro.domain.UseCaseExecutor
import com.jetpackduba.gitnuro.domain.extensions.nullIfEmpty
import com.jetpackduba.gitnuro.domain.interfaces.IStashPathsGitAction
import com.jetpackduba.gitnuro.domain.models.TaskType
import javax.inject.Inject

class StashPathsUseCase @Inject constructor(
    private val stashPathsGitAction: IStashPathsGitAction,
    private val useCaseExecutor: UseCaseExecutor,
) {
    operator fun invoke(paths: List<String>, message: String?) = useCaseExecutor.executeLaunch(
        taskType = TaskType.Stash,
        dataToRefresh = arrayOf(DataToRefresh.STATUS, DataToRefresh.STASHES, DataToRefresh.LOG),
    ) { repositoryPath ->
        stashPathsGitAction(repositoryPath, paths.distinct(), message?.nullIfEmpty)
    }
}
