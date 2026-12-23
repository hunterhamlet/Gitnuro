package com.jetpackduba.gitnuro.domain.interfaces

import com.jetpackduba.gitnuro.domain.errors.Either
import com.jetpackduba.gitnuro.domain.errors.GitError

interface IStashPathsGitAction {
    /**
     * Stashes only the given paths (files or directories, relative to the repository root), including their
     * staged, unstaged and untracked changes. The rest of the changes are kept.
     */
    suspend operator fun invoke(repositoryPath: String, paths: List<String>, message: String?): Either<Unit, GitError>
}
