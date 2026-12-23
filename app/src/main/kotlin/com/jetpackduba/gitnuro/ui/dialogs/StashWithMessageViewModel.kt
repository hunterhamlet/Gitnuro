package com.jetpackduba.gitnuro.ui.dialogs

import com.jetpackduba.gitnuro.TabViewModel
import com.jetpackduba.gitnuro.domain.usecases.StashChangesUseCase
import com.jetpackduba.gitnuro.domain.usecases.StashPathsUseCase
import javax.inject.Inject

class StashWithMessageViewModel @Inject constructor(
    private val stashChangesUseCase: StashChangesUseCase,
    private val stashPathsUseCase: StashPathsUseCase,
) : TabViewModel() {

    /** [paths] null stashes every change, otherwise only those paths */
    fun stash(message: String, paths: List<String>?) {
        if (paths == null) {
            stashChangesUseCase(message)
        } else {
            stashPathsUseCase(paths, message)
        }
    }
}
