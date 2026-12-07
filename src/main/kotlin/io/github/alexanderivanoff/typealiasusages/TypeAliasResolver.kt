package io.github.alexanderivanoff.typealiasusages

import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.project.Project
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiManager
import com.intellij.psi.PsiNamedElement
import com.intellij.psi.PsiReference
import com.intellij.psi.PsiTypeParameter
import com.intellij.psi.search.GlobalSearchScope
import com.intellij.psi.search.searches.ReferencesSearch
import com.intellij.psi.stubs.StubIndex
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.util.Processor
import org.jetbrains.kotlin.analysis.api.KaSession
import org.jetbrains.kotlin.analysis.api.analyze
import org.jetbrains.kotlin.analysis.api.symbols.KaTypeAliasSymbol
import org.jetbrains.kotlin.analysis.api.types.KaClassType
import org.jetbrains.kotlin.analysis.api.types.KaDefinitelyNotNullType
import org.jetbrains.kotlin.analysis.api.types.KaFlexibleType
import org.jetbrains.kotlin.analysis.api.types.KaType
import org.jetbrains.kotlin.analysis.api.types.KaTypeParameterType
import org.jetbrains.kotlin.asJava.classes.KtLightClass
import org.jetbrains.kotlin.idea.stubindex.KotlinTypeAliasByExpansionShortNameIndex
import org.jetbrains.kotlin.psi.KtClassOrObject
import org.jetbrains.kotlin.psi.KtEnumEntry
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtImportDirective
import org.jetbrains.kotlin.psi.KtObjectDeclaration
import org.jetbrains.kotlin.psi.KtTypeAlias

internal object TypeAliasResolver {

    private const val MAX_TYPE_DEPTH = 32

    fun isSupported(element: PsiElement): Boolean = when (element) {
        is KtTypeAlias -> element.name != null
        is KtEnumEntry -> false
        is KtObjectDeclaration -> !element.isObjectLiteral() && element.name != null
        is KtClassOrObject -> element.name != null
        is PsiTypeParameter -> false
        is PsiClass -> element.name != null
        else -> false
    }

    fun isAlias(element: PsiElement): Boolean = element is KtTypeAlias

    fun resolveRootTarget(element: PsiElement): PsiElement? = when (element) {
        is KtTypeAlias -> resolveAliasRoot(element)
        else -> normalizeClass(element)
    }

    fun findAliasesOf(target: PsiElement, project: Project): List<KtTypeAlias> =
        AliasSearch(target, project).run()

    private class AliasSearch(private val target: PsiElement, private val project: Project) {
        private val projectScope = GlobalSearchScope.projectScope(project)
        private val allScope = GlobalSearchScope.allScope(project)
        private val indexKey = KotlinTypeAliasByExpansionShortNameIndex.Helper.indexKey

        private val found = LinkedHashSet<KtTypeAlias>()
        private val checked = HashSet<KtTypeAlias>()
        private val searchedNames = HashSet<String>()
        private val scannedFiles = HashSet<KtFile>()
        private val queue = ArrayDeque<PsiElement>()

        fun run(): List<KtTypeAlias> {
            queue.add(target)
            while (queue.isNotEmpty()) {
                ProgressManager.checkCanceled()
                val element = queue.removeFirst()
                searchIndex(element)
                searchReferences(element)
            }
            return found.toList()
        }

        private fun searchIndex(element: PsiElement) {
            val name = (element as? PsiNamedElement)?.name ?: return
            if (!searchedNames.add(name)) return
            StubIndex.getElements(indexKey, name, project, allScope, KtTypeAlias::class.java)
                .forEach(::consider)
        }

        private fun searchReferences(element: PsiElement) {
            ReferencesSearch.search(element, projectScope, false).forEach(
                Processor<PsiReference> { reference ->
                    ProgressManager.checkCanceled()
                    collectFromReference(reference.element)
                    true
                },
            )
        }

        private fun collectFromReference(referenceElement: PsiElement) {
            val alias = PsiTreeUtil.getParentOfType(referenceElement, KtTypeAlias::class.java)
            val aliasTypeReference = alias?.getTypeReference()
            if (aliasTypeReference != null && PsiTreeUtil.isAncestor(aliasTypeReference, referenceElement, false)) {
                consider(alias)
                return
            }
            val import = PsiTreeUtil.getParentOfType(referenceElement, KtImportDirective::class.java) ?: return
            if (import.aliasName == null) return
            val file = import.containingKtFile
            if (!scannedFiles.add(file)) return
            PsiTreeUtil.findChildrenOfType(file, KtTypeAlias::class.java).forEach(::consider)
        }

        private fun consider(candidate: KtTypeAlias) {
            ProgressManager.checkCanceled()
            if (!checked.add(candidate)) return
            if (!mentionsTarget(candidate, target)) return
            val file = candidate.containingFile?.virtualFile
            if (file != null && projectScope.contains(file)) found += candidate
            queue.add(candidate)
        }
    }

    private fun mentionsTarget(alias: KtTypeAlias, target: PsiElement): Boolean = analyze(alias) {
        mentions(alias.symbol.expandedType, target, 0)
    }

    private fun KaSession.mentions(type: KaType, target: PsiElement, depth: Int): Boolean {
        if (depth > MAX_TYPE_DEPTH) return false
        return when (type) {
            is KaDefinitelyNotNullType -> mentions(type.original, target, depth + 1)
            is KaFlexibleType ->
                mentions(type.lowerBound, target, depth + 1) || mentions(type.upperBound, target, depth + 1)
            is KaClassType -> {
                val classPsi = type.expandedSymbol?.psi?.let(::normalizeClass)
                if (classPsi != null && isSameClass(classPsi, target)) return true
                val aliasSymbol = type.symbol as? KaTypeAliasSymbol
                if (aliasSymbol != null && mentions(aliasSymbol.expandedType, target, depth + 1)) return true
                type.typeArguments.any { argument ->
                    val argumentType = argument.type
                    argumentType != null && mentions(argumentType, target, depth + 1)
                }
            }
            else -> false
        }
    }

    private fun resolveAliasRoot(alias: KtTypeAlias): PsiElement? = analyze(alias) {
        val expandedType = alias.symbol.expandedType as? KaClassType ?: return@analyze null
        val ownTypeParameters = alias.typeParameters.toSet()
        val isPureRename = expandedType.typeArguments.all { argument ->
            val parameterType = argument.type as? KaTypeParameterType
            parameterType?.symbol?.psi in ownTypeParameters
        }
        if (!isPureRename) return@analyze null
        expandedType.expandedSymbol?.psi?.let(::normalizeClass)
    }

    private fun normalizeClass(element: PsiElement): PsiElement? = when (element) {
        is KtLightClass -> element.kotlinOrigin ?: element
        is KtClassOrObject -> element
        is PsiClass -> element
        else -> null
    }

    private fun isSameClass(a: PsiElement, b: PsiElement): Boolean {
        if (a == b) return true
        if (PsiManager.getInstance(a.project).areElementsEquivalent(a, b)) return true
        val fqA = qualifiedName(a) ?: return false
        return fqA == qualifiedName(b)
    }

    private fun qualifiedName(element: PsiElement): String? = when (element) {
        is KtClassOrObject -> element.fqName?.asString()
        is PsiClass -> element.qualifiedName
        else -> null
    }
}
