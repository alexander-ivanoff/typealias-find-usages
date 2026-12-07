@file:Suppress("DEPRECATION")

package io.github.alexanderivanoff.typealiasusages

import com.intellij.find.findUsages.AbstractFindUsagesDialog
import com.intellij.find.findUsages.FindUsagesHandler
import com.intellij.find.findUsages.FindUsagesOptions
import com.intellij.openapi.actionSystem.DataContext
import com.intellij.openapi.application.runReadAction
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiReference
import com.intellij.psi.search.GlobalSearchScope
import com.intellij.psi.search.SearchScope
import com.intellij.psi.search.searches.ReferencesSearch
import com.intellij.usageView.UsageInfo
import com.intellij.util.Processor
import org.jetbrains.kotlin.psi.KtTypeAlias

internal class TypeAliasAwareFindUsagesHandler(
    private val target: PsiElement,
    private val delegate: FindUsagesHandler,
) : FindUsagesHandler(target) {

    private val aliases: List<KtTypeAlias> by lazy {
        computeInReadAction(project, "Searching for typealiases") {
            TypeAliasResolver.findAliasesOf(target, project)
        }.orEmpty()
    }

    private val aliasSet: Set<KtTypeAlias> by lazy { aliases.toSet() }

    override fun getPrimaryElements(): Array<PsiElement> = delegate.primaryElements

    override fun getSecondaryElements(): Array<PsiElement> =
        (delegate.secondaryElements.asList() + aliases).distinct().toTypedArray()

    override fun getFindUsagesDialog(
        isSingleFile: Boolean,
        toShowInNewTab: Boolean,
        mustOpenInNewTab: Boolean,
    ): AbstractFindUsagesDialog = delegate.getFindUsagesDialog(isSingleFile, toShowInNewTab, mustOpenInNewTab)

    override fun getFindUsagesOptions(): FindUsagesOptions = delegate.findUsagesOptions

    override fun getFindUsagesOptions(dataContext: DataContext?): FindUsagesOptions =
        delegate.getFindUsagesOptions(dataContext)

    override fun processElementUsages(
        element: PsiElement,
        processor: Processor<in UsageInfo>,
        options: FindUsagesOptions,
    ): Boolean {
        if (element !is KtTypeAlias || element !in aliasSet) {
            return delegate.processElementUsages(element, processor, options)
        }
        if (!options.isUsages) return true
        return ReferencesSearch.search(element, options.searchScope, false).forEach(
            Processor<PsiReference> { reference ->
                val usage = runReadAction {
                    if (reference.element.isValid) UsageInfo(reference) else null
                }
                usage == null || processor.process(usage)
            },
        )
    }

    override fun processUsagesInText(
        element: PsiElement,
        processor: Processor<in UsageInfo>,
        searchScope: GlobalSearchScope,
    ): Boolean =
        if (element is KtTypeAlias && element in aliasSet) {
            super.processUsagesInText(element, processor, searchScope)
        } else {
            delegate.processUsagesInText(element, processor, searchScope)
        }

    override fun findReferencesToHighlight(target: PsiElement, searchScope: SearchScope): Collection<PsiReference> =
        delegate.findReferencesToHighlight(target, searchScope)

    override fun isSearchForTextOccurrencesAvailable(psiElement: PsiElement, isSingleFile: Boolean): Boolean =
        !isSingleFile

    override fun getHelpId(): String? = delegate.helpId
}
