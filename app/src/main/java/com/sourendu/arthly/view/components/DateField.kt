package com.sourendu.arthly.view.components

import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import com.sourendu.arthly.model.domain.LedgerDates
import java.time.ZoneId

/** Picks a day from [earliestMillis] up to today. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EntryDatePicker(
    selectedMillis: Long,
    earliestMillis: Long,
    onPick: (Long) -> Unit,
    onDismiss: () -> Unit
) {
    val zone = ZoneId.systemDefault()
    val now = System.currentTimeMillis()
    val today = LedgerDates.toPickerUtcMillis(now, zone)
    val earliest = LedgerDates.toPickerUtcMillis(earliestMillis, zone)
    val state = rememberDatePickerState(
        initialSelectedDateMillis = LedgerDates.toPickerUtcMillis(selectedMillis, zone),
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long): Boolean = utcTimeMillis in earliest..today
        }
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                // The picker speaks UTC midnight; the ledger speaks local days.
                state.selectedDateMillis?.let { onPick(LedgerDates.fromPickerUtcMillis(it, now, zone)) }
                onDismiss()
            }) { Text("Select") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    ) {
        DatePicker(state = state)
    }
}
