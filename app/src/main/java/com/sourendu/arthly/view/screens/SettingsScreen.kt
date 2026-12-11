package com.sourendu.arthly.view.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import com.sourendu.arthly.model.domain.AmountInput
import com.sourendu.arthly.model.domain.CategoryKey
import com.sourendu.arthly.model.domain.PlanSummary
import com.sourendu.arthly.model.domain.ThemeMode
import com.sourendu.arthly.model.domain.toFormattedRupees
import com.sourendu.arthly.view.components.EditPlanSplitsDialog
import com.sourendu.arthly.view.lock.DeviceAuth
import com.sourendu.arthly.viewmodel.SettingsUiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.time.LocalDate

class SettingsActions(
    val onSaveSalary: (salaryPaise: Long, salaryDay: Int) -> Unit,
    val onSavePlan: (splitsBps: Map<CategoryKey, Int>, applyNow: Boolean) -> Unit,
    val onAppLock: (Boolean) -> Unit,
    val onHideInRecents: (Boolean) -> Unit,
    val onTheme: (ThemeMode) -> Unit,
    val onExport: (write: suspend (String) -> Unit) -> Unit,
    /** Called before a system screen that the user comes back from. */
    val onBeforeExternalScreen: () -> Unit,
    val onMessage: (String) -> Unit
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    state: SettingsUiState,
    actions: SettingsActions,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val resolver = context.applicationContext.contentResolver
    var editingSalary by remember { mutableStateOf(false) }
    var editingPlan by remember { mutableStateOf(false) }

    // The system file picker: the app needs no storage permission and writes only where asked.
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) {
            actions.onExport { csv ->
                withContext(Dispatchers.IO) {
                    val stream = resolver.openOutputStream(uri, "wt") ?: throw IOException("No stream")
                    stream.bufferedWriter().use { it.write(csv) }
                }
            }
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        ScreenHeader(title = "Settings", onBack = onBack)
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Section("Salary and plan")
            val plan = state.plan
            SettingRow(
                title = "Salary and credit day",
                detail = plan?.let { "${it.monthlySalaryPaise.toFormattedRupees()} on day ${it.salaryDay}" }
            ) { editingSalary = true }
            SettingRow(
                title = "Plan split",
                detail = plan?.splitsBps?.values?.joinToString(" / ") { "${it / 100}" }
            ) { editingPlan = true }

            HorizontalDivider()
            Section("Privacy")
            SwitchRow(
                title = "App lock",
                detail = "Ask for your fingerprint or screen lock",
                checked = state.settings.isAppLockEnabled
            ) { wanted ->
                val activity = context as? FragmentActivity
                if (activity == null || !DeviceAuth.isAvailable(context)) {
                    actions.onMessage("Set a screen lock on your phone first.")
                } else {
                    // Proving it works before relying on it, in both directions.
                    DeviceAuth.prompt(
                        activity = activity,
                        title = if (wanted) "Turn on app lock" else "Turn off app lock",
                        onSuccess = { actions.onAppLock(wanted) },
                        onError = actions.onMessage
                    )
                }
            }
            SwitchRow(
                title = "Hide in recent apps",
                detail = "Also blocks screenshots",
                checked = state.settings.hideInRecents,
                onChange = actions.onHideInRecents
            )

            HorizontalDivider()
            Section("Appearance")
            FlowRow(
                modifier = Modifier.padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ThemeMode.entries.forEach { mode ->
                    FilterChip(
                        selected = state.settings.themeMode == mode,
                        onClick = { actions.onTheme(mode) },
                        label = { Text(mode.name.lowercase().replaceFirstChar(Char::uppercase)) }
                    )
                }
            }

            HorizontalDivider()
            Section("Data")
            SettingRow(title = "Export to CSV", detail = "All transactions, as a spreadsheet file") {
                actions.onBeforeExternalScreen()
                exportLauncher.launch("arthly-${LocalDate.now()}.csv")
            }

            HorizontalDivider()
            Section("About")
            val version = remember {
                context.packageManager.getPackageInfo(context.packageName, 0).versionName
            }
            SettingRow(
                title = "Arthly $version",
                detail = "Your data stays on this phone. The app has no internet access."
            )
        }
    }

    if (editingSalary) {
        SalarySettingsDialog(
            plan = state.plan,
            onSave = actions.onSaveSalary,
            onDismiss = { editingSalary = false }
        )
    }
    if (editingPlan) {
        EditPlanSplitsDialog(
            initialSplitsBps = state.plan?.splitsBps ?: CategoryKey.entries.associateWith { it.defaultSplitBps },
            onDismiss = { editingPlan = false },
            onSaveSplits = { splits, applyNow ->
                actions.onSavePlan(splits, applyNow)
                editingPlan = false
            }
        )
    }
}

@Composable
private fun SalarySettingsDialog(plan: PlanSummary?, onSave: (Long, Int) -> Unit, onDismiss: () -> Unit) {
    var salary by remember { mutableStateOf(AmountInput.fromPaise(plan?.monthlySalaryPaise ?: 0L)) }
    var day by remember { mutableStateOf(plan?.salaryDay?.toString().orEmpty()) }
    val paise = AmountInput.toPaise(salary)
    val dayNumber = day.toIntOrNull()?.takeIf { it in 1..31 }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Salary and credit day") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = salary,
                    onValueChange = { salary = AmountInput.accept(salary, it) },
                    label = { Text("Monthly salary (₹)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                )
                OutlinedTextField(
                    value = day,
                    onValueChange = { input -> day = input.filter { it.isDigit() }.take(2) },
                    label = { Text("Salary day (1–31)") },
                    isError = dayNumber == null,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = paise > 0 && dayNumber != null,
                onClick = {
                    onSave(paise, dayNumber!!)
                    onDismiss()
                }
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun Section(title: String) {
    Text(
        title,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 20.dp, top = 16.dp, bottom = 4.dp)
    )
}

@Composable
private fun SettingRow(title: String, detail: String?, onClick: (() -> Unit)? = null) {
    val clickable = if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier
    Column(clickable.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        if (detail != null) {
            Text(
                detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun SwitchRow(title: String, detail: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = Role.Switch, onValueChange = onChange)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(
                detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}
