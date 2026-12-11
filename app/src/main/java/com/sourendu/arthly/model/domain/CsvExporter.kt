package com.sourendu.arthly.model.domain

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

data class CsvRow(
    val dateMillis: Long,
    val type: TransactionType,
    val category: String,
    val subcategory: String,
    val amountPaise: Long,
    val account: String,
    val status: TransactionStatus,
    val note: String
)

/**
 * Comma-separated history. Text the user typed is always quoted, and anything a spreadsheet would
 * run as a formula is prefixed with an apostrophe.
 */
object CsvExporter {
    private const val HEADER = "Date,Type,Category,Subcategory,Amount (INR),Account,Status,Note"
    private val formulaStarts = charArrayOf('=', '+', '-', '@', '\t', '\r')
    private val dateFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.US)

    fun export(rows: List<CsvRow>, zone: ZoneId): String = buildString {
        append(HEADER).append('\n')
        rows.forEach { row ->
            val date = Instant.ofEpochMilli(row.dateMillis).atZone(zone).format(dateFormat)
            val rupees = "${row.amountPaise / 100}.${(row.amountPaise % 100).toString().padStart(2, '0')}"
            listOf(
                date, row.type.name, text(row.category), text(row.subcategory), rupees,
                text(row.account), row.status.name, text(row.note)
            ).joinTo(this, ",")
            append('\n')
        }
    }

    private fun text(value: String): String {
        val safe = if (value.isNotEmpty() && value[0] in formulaStarts) "'$value" else value
        return "\"${safe.replace("\"", "\"\"")}\""
    }
}
