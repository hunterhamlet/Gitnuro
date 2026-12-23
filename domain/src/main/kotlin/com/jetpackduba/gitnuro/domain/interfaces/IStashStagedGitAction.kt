package com.jetpackduba.gitnuro.domain.interfaces

import com.jetpackduba.gitnuro.domain.errors.Either
import com.jetpackduba.gitnuro.domain.errors.GitError

interface IStashStagedGitAction {
    /** Stashes only the staged changes (like `git stash push --staged`), unstaged and untracked changes are kept */
    suspend operator fun invoke(repositoryPath: String, message: String?): Either<Unit, GitError>
}
