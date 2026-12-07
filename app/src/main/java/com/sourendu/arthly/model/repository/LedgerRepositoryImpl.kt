package com.sourendu.arthly.model.repository

import com.sourendu.arthly.model.database.ArthlyDatabase
import com.sourendu.arthly.model.database.TransactionEntity
import com.sourendu.arthly.model.domain.BudgetRuleException
import com.sourendu.arthly.model.domain.DashboardCalculator
import com.sourendu.arthly.model.domain.LedgerDates
import com.sourendu.arthly.model.domain.TimeProvider
import com.sourendu.arthly.model.domain.TransactionItem
import com.sourendu.arthly.model.domain.TransactionKind
import com.sourendu.arthly.model.domain.TransactionStatus
import com.sourendu.arthly.model.domain.TransactionType
import com.sourendu.arthly.model.domain.repository.LedgerRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import java.text.SimpleDateFormat
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class LedgerRepositoryImpl @Inject constructor(
    private val db: ArthlyDatabase,
    private val time: TimeProvider
) : LedgerRepository {

    private val dao = db.dao()

    override fun getAllTransactions(): Flow<List<TransactionItem>> =
        combine(dao.getAllTransactions(), dao.getAllSubcategories(), dao.getAllAccounts()) { rows, subs, accounts ->
            val subsById = subs.associate { it.id to it.toInfo() }
            val accountsById = accounts.associate { it.id to it.toDomain() }
            rows.map { DashboardCalculator.transactionItem(it.toEntry(), subsById, accountsById) }
        }

    override suspend fun addTransaction(
        type: TransactionType,
        amountPaise: Long,
        subcategoryId: String,
        accountId: String,
        status: TransactionStatus,
        dateMillis: Long?,
        note: String,
        fundingSourceId: String?,
        plannedItemId: String?
    ): String = db.write {
        if (amountPaise <= 0) throw BudgetRuleException("Amount must be greater than zero.")
        // A late salary never blocks logging: the open cycle keeps running. Income is never invented.
        val cycle = dao.getActiveCycleDirect() ?: dao.getLatestCycleDirect()
            ?: throw BudgetRuleException("Credit your salary before recording transactions.")
        val sub = dao.getAllSubcategoriesDirect().firstOrNull { it.id == subcategoryId }
            ?: throw BudgetRuleException("Pick a subcategory.")

        val zone = time.zone()
        val now = time.nowMillis()
        val entryMillis = dateMillis ?: now
        // Earlier cycles are closed: changing them would invalidate what was carried forward.
        // Compared by day: the picker reports a day, and older cycles started at their credit's time of day.
        val cycleStart = LedgerDates.toLocalDate(cycle.startDateMillis, zone)
        if (LedgerDates.toLocalDate(entryMillis, zone) < cycleStart) {
            val started = cycleStart.format(DateTimeFormatter.ofPattern("d MMM yyyy"))
            throw BudgetRuleException("Entries before $started belong to a past cycle, which can't be changed yet.")
        }
        // Money not yet spent stays unpaid until its day arrives.
        val isFuture = entryMillis > LedgerDates.endOfDayMillis(LedgerDates.toLocalDate(now, zone), zone)

        val movesFund = type == TransactionType.CONTRIBUTION || type == TransactionType.WITHDRAWAL
        val id = UUID.randomUUID().toString()
        dao.insertTransaction(
            TransactionEntity(
                id = id,
                cycleId = cycle.id,
                type = type,
                status = if (isFuture) TransactionStatus.UNPAID else status,
                amountPaise = amountPaise,
                dateMillis = entryMillis,
                subcategoryId = subcategoryId,
                categoryKeySnapshot = sub.categoryKey,
                accountId = accountId,
                fundingSourceId = fundingSourceId,
                plannedItemId = plannedItemId,
                note = note,
                createdAtMillis = now,
                fundId = if (movesFund) dao.getFundBySubcategory(subcategoryId)?.id else null,
                kind = if (plannedItemId != null) TransactionKind.PLANNED else TransactionKind.USER
            )
        )
        id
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
        val rows = dao.getAllTransactionsDirect()
        val subs = dao.getAllSubcategoriesDirect().associateBy { it.id }
        val accounts = dao.getAllAccountsDirect().associateBy { it.id }

        val csv = StringBuilder("Date,Type,Category,Subcategory,Amount (INR),Account,Status,Note\n")
        val dateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
        rows.forEach { row ->
            val rupees = row.amountPaise.toDouble() / 100.0
            csv.append("${dateFormat.format(Date(row.dateMillis))},")
            csv.append("${row.type},")
            csv.append("${row.categoryKeySnapshot?.name.orEmpty()},")
            csv.append("\"${subs[row.subcategoryId]?.name.orEmpty()}\",")
            csv.append("%.2f,".format(Locale.US, rupees))
            csv.append("\"${accounts[row.accountId]?.name ?: ""}\",")
            csv.append("${row.status},")
            csv.append("\"${row.note.replace("\"", "\"\"")}\"\n")
        }
        return csv.toString()
    }
}
