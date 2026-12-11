package com.sourendu.arthly.view.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.sourendu.arthly.model.domain.Account
import com.sourendu.arthly.model.domain.AmountInput
import com.sourendu.arthly.model.domain.CategoryBehaviour
import com.sourendu.arthly.model.domain.CategoryKey
import com.sourendu.arthly.model.domain.CategorySummary
import com.sourendu.arthly.model.domain.FundSummary
import com.sourendu.arthly.model.domain.SubcategorySummary
import com.sourendu.arthly.model.domain.TransactionDraft
import com.sourendu.arthly.model.domain.TransactionItem
import com.sourendu.arthly.model.domain.TransactionStatus
import com.sourendu.arthly.model.domain.TransactionType
import com.sourendu.arthly.model.domain.toFormattedRupees

/** What the form chooses from. It changes while the form is open, so nothing here is copied. */
data class TransactionFormData(
    val categories: List<CategorySummary> = emptyList(),
    val accounts: List<Account> = emptyList(),
    val funds: List<FundSummary> = emptyList(),
    /** The user's latest entries, most recent first. */
    val recents: List<TransactionItem> = emptyList(),
    /** The first day the entry may be dated. */
    val earliestDateMillis: Long = 0L
) {
    val spendCategories: List<CategorySummary>
        get() = categories.filter { it.key.behaviour == CategoryBehaviour.SPEND }

    private val spendSubs: List<SubcategorySummary>
        get() = spendCategories.flatMap { it.subcategories }.filter { !it.isGeneral }

    fun spendSub(id: String?): SubcategorySummary? = spendSubs.firstOrNull { it.id == id }

    /** Subcategories used lately, newest first, for one-tap picking. */
    val recentSubs: List<SubcategorySummary>
        get() = recents.mapNotNull { spendSub(it.subcategoryId) }.distinctBy { it.id }.take(4)
}

/**
 * What the user has typed and picked. Only real choices are stored: until the user picks, each
 * getter falls back to what they used last, so late-loading data is never missed.
 */
@Stable
class TransactionFormState(
    type: TransactionType,
    amountText: String,
    categoryKey: CategoryKey?,
    subcategoryId: String?,
    accountId: String?,
    fundingSourceId: String?,
    note: String,
    dateMillis: Long,
    status: TransactionStatus
) {
    var type by mutableStateOf(type)
    var amountText by mutableStateOf(amountText)
    var pickedCategory by mutableStateOf(categoryKey)
    var pickedSubcategoryId by mutableStateOf(subcategoryId)
    var pickedAccountId by mutableStateOf(accountId)
    var fundingSourceId by mutableStateOf(fundingSourceId)
    var note by mutableStateOf(note)
    var dateMillis by mutableStateOf(dateMillis)
    var status by mutableStateOf(status)

    val amountPaise: Long get() = AmountInput.toPaise(amountText)
    val isSpending: Boolean get() = type == TransactionType.EXPENSE || type == TransactionType.REFUND
    val isSaving: Boolean
        get() = type == TransactionType.CONTRIBUTION || type == TransactionType.WITHDRAWAL

    private fun lastUsed(data: TransactionFormData): TransactionItem? =
        data.recents.firstOrNull { it.type == type }

    fun category(data: TransactionFormData): CategorySummary? {
        val key = pickedCategory
            ?: data.spendSub(pickedSubcategoryId ?: lastUsed(data)?.subcategoryId)?.categoryKey
        return data.spendCategories.firstOrNull { it.key == key } ?: data.spendCategories.firstOrNull()
    }

    fun subcategoryId(data: TransactionFormData): String? = when {
        // A pick is kept even if its fund is gone, so editing an old entry never moves it silently.
        isSaving -> pickedSubcategoryId ?: data.funds.firstOrNull()?.subcategoryId
        isSpending -> {
            val category = category(data)
            val inCategory = category?.subcategories.orEmpty().filter { !it.isGeneral }
            // A pick that isn't listed any more (an edit of a removed subcategory) is kept.
            val picked = pickedSubcategoryId
            if (picked != null && data.spendSub(picked)?.categoryKey.let { it == null || it == category?.key }) {
                picked
            } else {
                lastUsed(data)?.subcategoryId?.takeIf { id -> inCategory.any { it.id == id } }
                    ?: inCategory.firstOrNull()?.id
            }
        }
        else -> null
    }

    fun accountId(data: TransactionFormData): String? =
        pickedAccountId
            ?: lastUsed(data)?.accountId?.takeIf { id -> data.accounts.any { it.id == id } }
            ?: data.accounts.firstOrNull()?.id

    fun needsNote(data: TransactionFormData): Boolean =
        isSpending && data.spendSub(subcategoryId(data))?.name.equals("Other", ignoreCase = true)

    /** The fund whose balance this entry draws on, if any. */
    private fun drawnFund(data: TransactionFormData): FundSummary? = when (type) {
        TransactionType.WITHDRAWAL -> data.funds.firstOrNull { it.subcategoryId == subcategoryId(data) }
        TransactionType.EXPENSE -> data.funds.firstOrNull { it.id == fundingSourceId }
        else -> null
    }

    /** Why a new entry can't be saved yet, for the user. Edits are checked when saved. */
    fun fundShortfall(data: TransactionFormData): String? {
        val fund = drawnFund(data) ?: return null
        return if (amountPaise > fund.currentBalancePaise) {
            "${fund.name} only has ${fund.currentBalancePaise.toFormattedRupees()}."
        } else null
    }

    /** Null while something required is missing. */
    fun draft(data: TransactionFormData): TransactionDraft? {
        val account = accountId(data) ?: return null
        val sub = subcategoryId(data)
        if (amountPaise <= 0) return null
        if (type != TransactionType.INCOME && sub == null) return null
        if (needsNote(data) && note.isBlank()) return null
        return TransactionDraft(
            type = type,
            amountPaise = amountPaise,
            subcategoryId = sub,
            accountId = account,
            status = status,
            dateMillis = dateMillis,
            note = note.trim(),
            fundingSourceId = fundingSourceId.takeIf { isSpending }
        )
    }
}

private val formSaver = listSaver<TransactionFormState, Any?>(
    save = {
        listOf(
            it.type.name, it.amountText, it.pickedCategory?.name, it.pickedSubcategoryId, it.pickedAccountId,
            it.fundingSourceId, it.note, it.dateMillis, it.status.name
        )
    },
    restore = { values ->
        TransactionFormState(
            type = TransactionType.valueOf(values[0] as String),
            amountText = values[1] as String,
            categoryKey = (values[2] as String?)?.let(CategoryKey::valueOf),
            subcategoryId = values[3] as String?,
            accountId = values[4] as String?,
            fundingSourceId = values[5] as String?,
            note = values[6] as String,
            dateMillis = values[7] as Long,
            status = TransactionStatus.valueOf(values[8] as String)
        )
    }
)

/** An empty form, or one filled with [initial] for editing. */
@Composable
fun rememberTransactionFormState(initial: TransactionItem? = null): TransactionFormState =
    rememberSaveable(initial?.id, saver = formSaver) {
        TransactionFormState(
            type = initial?.type ?: TransactionType.EXPENSE,
            amountText = AmountInput.fromPaise(initial?.amountPaise ?: 0L),
            categoryKey = initial?.categoryKey,
            subcategoryId = initial?.subcategoryId,
            accountId = initial?.accountId,
            fundingSourceId = initial?.fundingSourceId,
            note = initial?.note.orEmpty(),
            dateMillis = initial?.dateMillis ?: System.currentTimeMillis(),
            status = initial?.status ?: TransactionStatus.PAID
        )
    }
