package com.jetpackduba.gitnuro.ui.dialogs

import com.jetpackduba.gitnuro.TabViewModel
import com.jetpackduba.gitnuro.domain.usecases.StashPathsUseCase
import com.jetpackduba.gitnuro.domain.usecases.StashStagedOrAllUseCase
import javax.inject.Inject

class StashWithMessageViewModel @Inject constructor(
    private val stashStagedOrAllUseCase: StashStagedOrAllUseCase,
    private val stashPathsUseCase: StashPathsUseCase,
) : TabViewModel() {

    /** [paths] null stashes the staged changes (or every change if nothing is staged), otherwise only those paths */
    fun stash(message: String, paths: List<String>?) {
        if (paths == null) {
            stashStagedOrAllUseCase(message)
        } else {
            stashPathsUseCase(paths, message)
        }
    }
}
