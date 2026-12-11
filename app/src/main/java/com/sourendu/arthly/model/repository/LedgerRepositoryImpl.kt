package com.sourendu.arthly.model.repository

import com.sourendu.arthly.model.database.ArthlyDatabase
import com.sourendu.arthly.model.database.BudgetCycleEntity
import com.sourendu.arthly.model.database.SubcategoryEntity
import com.sourendu.arthly.model.database.TransactionEditEntity
import com.sourendu.arthly.model.database.TransactionEntity
import com.sourendu.arthly.model.domain.AmountInput
import com.sourendu.arthly.model.domain.BudgetRuleException
import com.sourendu.arthly.model.domain.CategoryBehaviour
import com.sourendu.arthly.model.domain.CsvExporter
import com.sourendu.arthly.model.domain.CsvRow
import com.sourendu.arthly.model.domain.CycleInfo
import com.sourendu.arthly.model.domain.DashboardCalculator
import com.sourendu.arthly.model.domain.LedgerDates
import com.sourendu.arthly.model.domain.Money
import com.sourendu.arthly.model.domain.TimeProvider
import com.sourendu.arthly.model.domain.TransactionDraft
import com.sourendu.arthly.model.domain.TransactionEdit
import com.sourendu.arthly.model.domain.TransactionItem
import com.sourendu.arthly.model.domain.TransactionKind
import com.sourendu.arthly.model.domain.TransactionStatus
import com.sourendu.arthly.model.domain.TransactionType
import com.sourendu.arthly.model.domain.repository.LedgerRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

private const val RECENT_LIMIT = 40
private const val DUPLICATE_WINDOW_MILLIS = 60_000L

@Singleton
class LedgerRepositoryImpl @Inject constructor(
    private val db: ArthlyDatabase,
    private val time: TimeProvider
) : LedgerRepository {

    private val dao = db.dao()

    /** What a checked entry resolves to. */
    private class Resolved(val sub: SubcategoryEntity?, val fundId: String?)

    private fun items(rows: Flow<List<TransactionEntity>>): Flow<List<TransactionItem>> =
        combine(rows, dao.getAllSubcategories(), dao.getAllAccounts()) { list, subs, accounts ->
            val subsById = subs.associate { it.id to it.toInfo() }
            val accountsById = accounts.associate { it.id to it.toDomain() }
            list.map { DashboardCalculator.transactionItem(it.toEntry(), subsById, accountsById) }
        }

    override fun getAllTransactions(): Flow<List<TransactionItem>> = items(dao.getAllTransactions())

    override fun getCycleTransactions(cycleId: String): Flow<List<TransactionItem>> =
        items(dao.getTransactionsForCycle(cycleId))

    override fun getCycles(): Flow<List<CycleInfo>> =
        dao.getAllCycles().map { cycles -> cycles.map { it.toInfo() } }

    override fun getRecentEntries(): Flow<List<TransactionItem>> =
        items(dao.getRecentUserTransactions(RECENT_LIMIT))

    override fun getTransaction(id: String): Flow<TransactionItem?> =
        items(dao.observeTransaction(id).map { listOfNotNull(it) }).map { it.firstOrNull() }

    override fun getTransactionEdits(id: String): Flow<List<TransactionEdit>> =
        dao.getTransactionEdits(id).map { edits -> edits.map { TransactionEdit(it.editedAtMillis, it.summary) } }

    override suspend fun isRecentDuplicate(draft: TransactionDraft): Boolean =
        dao.countRecentIdentical(
            type = draft.type.name,
            amountPaise = draft.amountPaise,
            subcategoryId = draft.subcategoryId,
            accountId = draft.accountId,
            sinceMillis = time.nowMillis() - DUPLICATE_WINDOW_MILLIS
        ) > 0

    override suspend fun addTransaction(
        type: TransactionType,
        amountPaise: Long,
        subcategoryId: String?,
        accountId: String,
        status: TransactionStatus,
        dateMillis: Long?,
        note: String,
        fundingSourceId: String?,
        plannedItemId: String?
    ): String = db.write {
        // A late salary never blocks logging: the open cycle keeps running. Income is never invented.
        val cycle = dao.getActiveCycleDirect() ?: dao.getLatestCycleDirect()
            ?: throw BudgetRuleException("Credit your salary before recording transactions.")
        val now = time.nowMillis()
        val entryMillis = dateMillis ?: now
        requireNotBeforeCycle(cycle, entryMillis)
        val resolved = resolve(type, amountPaise, subcategoryId, fundingSourceId, existing = null)

        val id = UUID.randomUUID().toString()
        keepingFundsSolvent(listOfNotNull(resolved.fundId, fundingSourceId)) {
            dao.insertTransaction(
                TransactionEntity(
                    id = id,
                    cycleId = cycle.id,
                    type = type,
                    // Money not yet spent stays unpaid until its day arrives.
                    status = if (isFuture(entryMillis)) TransactionStatus.UNPAID else status,
                    amountPaise = amountPaise,
                    dateMillis = entryMillis,
                    subcategoryId = resolved.sub?.id,
                    categoryKeySnapshot = resolved.sub?.categoryKey,
                    accountId = accountId,
                    fundingSourceId = fundingSourceId,
                    plannedItemId = plannedItemId,
                    note = note,
                    createdAtMillis = now,
                    fundId = resolved.fundId,
                    kind = if (plannedItemId != null) TransactionKind.PLANNED else TransactionKind.USER
                )
            )
        }
        id
    }

    override suspend fun editTransaction(id: String, draft: TransactionDraft) = db.write {
        val row = dao.getTransactionById(id)?.takeIf { !it.isDeleted }
            ?: throw BudgetRuleException("This entry no longer exists.")
        if (row.kind != TransactionKind.USER) {
            throw BudgetRuleException("Salary and bill entries can't be edited here.")
        }
        val cycle = dao.getCycleById(row.cycleId) ?: throw BudgetRuleException("This entry has no cycle.")
        if (draft.dateMillis != row.dateMillis) {
            requireNotBeforeCycle(cycle, draft.dateMillis)
            if (cycle.isClosed) requireNotAfterCycle(cycle, draft.dateMillis)
        }
        val resolved = resolve(draft.type, draft.amountPaise, draft.subcategoryId, draft.fundingSourceId, row)
        val updated = row.copy(
            type = draft.type,
            status = if (isFuture(draft.dateMillis)) TransactionStatus.UNPAID else draft.status,
            amountPaise = draft.amountPaise,
            dateMillis = draft.dateMillis,
            subcategoryId = resolved.sub?.id,
            // The category recorded at the time stays unless the entry is filed somewhere else.
            categoryKeySnapshot = if (resolved.sub?.id == row.subcategoryId) row.categoryKeySnapshot
            else resolved.sub?.categoryKey,
            accountId = draft.accountId,
            fundingSourceId = draft.fundingSourceId,
            fundId = resolved.fundId,
            note = draft.note
        )
        if (updated == row) return@write

        val changes = if (cycle.isClosed) describeChanges(row, updated) else null
        keepingFundsSolvent(
            listOfNotNull(row.fundId, row.fundingSourceId, updated.fundId, updated.fundingSourceId)
        ) {
            dao.updateTransaction(updated)
        }
        if (changes != null) {
            dao.insertTransactionEdit(
                TransactionEditEntity(UUID.randomUUID().toString(), id, time.nowMillis(), changes)
            )
        }
    }

    override suspend fun deleteTransaction(id: String) {
        deleteTransactions(setOf(id))
    }

    override suspend fun deleteTransactions(ids: Set<String>): Set<String> = db.write {
        val deletable = ids.filter { id ->
            val row = dao.getTransactionById(id)
            row != null && !row.isDeleted && row.kind == TransactionKind.USER
        }
        // Chunked to stay under SQLite's bound-parameter limit.
        deletable.chunked(500).forEach { dao.setTransactionsDeleted(it, true) }
        deletable.toSet()
    }

    override suspend fun restoreTransactions(ids: Set<String>) = db.write {
        ids.chunked(500).forEach { dao.setTransactionsDeleted(it, false) }
    }

    override suspend fun exportTransactionsCsv(): String {
        val subs = dao.getAllSubcategoriesDirect().associateBy { it.id }
        val accounts = dao.getAllAccountsDirect().associateBy { it.id }
        val rows = dao.getAllTransactionsDirect().map { row ->
            CsvRow(
                dateMillis = row.dateMillis,
                type = row.type,
                category = row.categoryKeySnapshot?.displayName.orEmpty(),
                subcategory = subs[row.subcategoryId]?.name.orEmpty(),
                amountPaise = row.amountPaise,
                account = accounts[row.accountId]?.name.orEmpty(),
                status = row.status,
                note = row.note
            )
        }
        return CsvExporter.export(rows, time.zone())
    }

    /** The type rules. An edit may keep a subcategory or fund that has since been retired. */
    private suspend fun resolve(
        type: TransactionType,
        amountPaise: Long,
        subcategoryId: String?,
        fundingSourceId: String?,
        existing: TransactionEntity?
    ): Resolved {
        if (amountPaise <= 0) throw BudgetRuleException("Amount must be greater than zero.")
        if (amountPaise > AmountInput.MAX_PAISE) throw BudgetRuleException("That amount is too large.")
        if (type == TransactionType.TRANSFER) throw BudgetRuleException("Transfers aren't available yet.")
        val isSpending = type == TransactionType.EXPENSE || type == TransactionType.REFUND

        if (fundingSourceId != null && fundingSourceId != existing?.fundingSourceId) {
            val fund = dao.getFundById(fundingSourceId)
            if (!isSpending || fund == null || fund.isArchived || fund.categoryKey.behaviour == CategoryBehaviour.SPEND) {
                throw BudgetRuleException("Pick a Safety Net or Wealth Building fund to pay from.")
            }
        }
        // Income belongs to no spending category.
        if (type == TransactionType.INCOME) return Resolved(null, null)

        val sub = dao.getAllSubcategoriesDirect().firstOrNull { it.id == subcategoryId }
            ?: throw BudgetRuleException("Pick a subcategory.")
        val sameSub = existing != null && existing.subcategoryId == sub.id
        if (sub.isArchived && !sameSub) throw BudgetRuleException("\"${sub.name}\" has been removed.")

        if (isSpending) {
            val unchanged = sameSub && existing?.type == type
            if (!unchanged && sub.categoryKey.behaviour != CategoryBehaviour.SPEND) {
                throw BudgetRuleException("Record money for ${sub.categoryKey.displayName} as a contribution.")
            }
            return Resolved(sub, null)
        }
        val keptFund = if (sameSub && existing?.type == type) existing.fundId else null
        val fundId = keptFund ?: dao.getFundBySubcategory(sub.id)?.id
            ?: throw BudgetRuleException("Add a goal or fund for \"${sub.name}\" first.")
        return Resolved(sub, fundId)
    }

    /** Rejects a write that leaves a fund overdrawn, or deeper in the red than it was. */
    private suspend fun keepingFundsSolvent(fundIds: List<String>, change: suspend () -> Unit) {
        val before = fundIds.distinct().associateWith { dao.getFundBalanceDirect(it) ?: 0L }
        change()
        before.forEach { (fundId, previous) ->
            val after = dao.getFundBalanceDirect(fundId) ?: return@forEach
            if (after < 0 && after < previous) {
                val name = dao.getFundById(fundId)?.name ?: "The fund"
                throw BudgetRuleException("$name only has ${Money.format(maxOf(previous, 0L))}.")
            }
        }
    }

    private fun isFuture(millis: Long): Boolean {
        val zone = time.zone()
        return millis > LedgerDates.endOfDayMillis(LedgerDates.toLocalDate(time.nowMillis(), zone), zone)
    }

    private fun day(millis: Long): LocalDate = LedgerDates.toLocalDate(millis, time.zone())

    private fun LocalDate.pretty(): String = format(DateTimeFormatter.ofPattern("d MMM yyyy"))

    // Compared by day: the picker reports a day, and older cycles started at their credit's time of day.
    private fun requireNotBeforeCycle(cycle: BudgetCycleEntity, millis: Long) {
        val start = day(cycle.startDateMillis)
        if (day(millis) < start) {
            throw BudgetRuleException("Entries before ${start.pretty()} belong to a past cycle.")
        }
    }

    private suspend fun requireNotAfterCycle(cycle: BudgetCycleEntity, millis: Long) {
        val next = dao.getAllCyclesDirect().firstOrNull { it.previousCycleId == cycle.id }
        val last = next?.let { day(it.startDateMillis) } ?: day(cycle.endDateMillis)
        if (day(millis) > last) {
            throw BudgetRuleException("This entry's cycle ended on ${last.pretty()}.")
        }
    }

    private suspend fun describeChanges(old: TransactionEntity, new: TransactionEntity): String {
        val subs = dao.getAllSubcategoriesDirect().associate { it.id to it.name }
        val accounts = dao.getAllAccountsDirect().associate { it.id to it.name }
        val changes = mutableListOf<String>()
        fun note(label: String, from: String, to: String) {
            if (from != to) changes += "$label: $from → $to"
        }
        note("Type", old.type.name.lowercase(), new.type.name.lowercase())
        note("Status", old.status.name.lowercase(), new.status.name.lowercase())
        note("Amount", Money.format(old.amountPaise), Money.format(new.amountPaise))
        note("Date", day(old.dateMillis).pretty(), day(new.dateMillis).pretty())
        note("Subcategory", subs[old.subcategoryId] ?: "none", subs[new.subcategoryId] ?: "none")
        note("Account", accounts[old.accountId].orEmpty(), accounts[new.accountId].orEmpty())
        note("Note", "\"${old.note}\"", "\"${new.note}\"")
        if (old.fundingSourceId != new.fundingSourceId) changes += "Funding source changed"
        return changes.joinToString("\n")
    }
}
