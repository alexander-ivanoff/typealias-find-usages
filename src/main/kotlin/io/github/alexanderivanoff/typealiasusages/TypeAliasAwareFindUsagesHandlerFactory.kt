package io.github.alexanderivanoff.typealiasusages

import com.intellij.find.findUsages.FindUsagesHandler
import com.intellij.find.findUsages.FindUsagesHandlerFactory
import com.intellij.openapi.project.DumbService
import com.intellij.psi.PsiElement

class TypeAliasAwareFindUsagesHandlerFactory : FindUsagesHandlerFactory() {

    override fun canFindUsages(element: PsiElement): Boolean = TypeAliasResolver.isSupported(element)

    override fun createFindUsagesHandler(element: PsiElement, forHighlightUsages: Boolean): FindUsagesHandler? {
        if (forHighlightUsages) return null
        val project = element.project
        if (DumbService.isDumb(project)) return null

        val target = if (TypeAliasResolver.isAlias(element)) {
            computeInReadAction(project, "Resolving typealias") { TypeAliasResolver.resolveRootTarget(element) }
        } else {
            TypeAliasResolver.resolveRootTarget(element)
        } ?: return null

        val delegate = EP_NAME.getExtensions(project)
            .asSequence()
            .filter { it !is TypeAliasAwareFindUsagesHandlerFactory }
            .filter { it.canFindUsages(target) }
            .mapNotNull { it.createFindUsagesHandler(target, false) }
            .firstOrNull()
            ?: return null
        if (delegate === FindUsagesHandler.NULL_HANDLER) return delegate

        return TypeAliasAwareFindUsagesHandler(target, delegate)
    }
}
