@file:Suppress("DEPRECATION")

package io.github.alexanderivanoff.typealiasusages

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.runReadAction
import com.intellij.openapi.progress.ProcessCanceledException
import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.project.IndexNotReadyException
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.ThrowableComputable

internal fun <T> computeInReadAction(project: Project, title: String, compute: () -> T): T? {
    if (!ApplicationManager.getApplication().isDispatchThread) {
        return try {
            runReadAction(compute)
        } catch (_: IndexNotReadyException) {
            null
        }
    }
    return try {
        ProgressManager.getInstance().runProcessWithProgressSynchronously(
            ThrowableComputable<T, RuntimeException> { runReadAction(compute) },
            title,
            true,
            project,
        )
    } catch (_: ProcessCanceledException) {
        null
    } catch (_: IndexNotReadyException) {
        null
    }
}
