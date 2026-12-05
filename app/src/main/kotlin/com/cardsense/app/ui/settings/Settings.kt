@file:OptIn(ExperimentalMaterial3Api::class)

package com.cardsense.app.ui.settings

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.os.LocaleListCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.cardsense.app.BuildConfig
import com.cardsense.app.R
import com.cardsense.app.ui.common.rememberMoneyFormatter
import com.cardsense.data.repo.BackupService
import com.cardsense.data.repo.IncomeRepository
import com.cardsense.data.repo.IncomeSource
import com.cardsense.data.repo.LearnedFormatsRepository
import com.cardsense.app.notify.NotificationPermissionCard
import com.cardsense.app.sms.AutoTrackingCard
import com.cardsense.app.sms.hasPermission
import com.cardsense.app.sms.rememberReceiveSmsGranted
import com.cardsense.app.ui.common.BudgetDialog
import com.cardsense.app.ui.common.SectionCard
import com.cardsense.app.ui.common.findActivity
import com.cardsense.core.model.ThemeMode
import com.cardsense.data.repo.BudgetRepository
import com.cardsense.data.repo.DataWiper
import com.cardsense.data.repo.DemoDataRepository
import com.cardsense.data.repo.SettingsRepository
import com.cardsense.data.sms.SmsInboxImporter
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject
import kotlin.system.exitProcess

data class SettingsUiState(
    val theme: ThemeMode = ThemeMode.DARK,
    val budgetMinor: Long? = null,
    val demoActive: Boolean = false,
    val autoRecord: Boolean = true,
    val notifyTransactions: Boolean = true,
    val notifyBudget: Boolean = true,
    val monthStartDay: Int = 1,
    val incomeSources: List<IncomeSource> = emptyList(),
    val learnedFormats: Int = 0,
    val allowedSenders: String = "",
    val dailySummary: Boolean = true,
    val weeklySummary: Boolean = true,
    val appLock: Boolean = false,
)

sealed interface BackupState {
    data object Idle : BackupState
    data object Working : BackupState
    data class Saved(val transactions: Int) : BackupState
    data class Restored(val transactions: Int) : BackupState
    data object WrongPassword : BackupState
    data object Failed : BackupState
}

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val settings: SettingsRepository,
    private val budgets: BudgetRepository,
    private val demo: DemoDataRepository,
    private val wiper: DataWiper,
    private val importer: SmsInboxImporter,
    private val income: IncomeRepository,
    private val learned: LearnedFormatsRepository,
    private val backups: BackupService,
) : ViewModel() {

    val state: StateFlow<SettingsUiState> = combine(
        settings.themeMode,
        budgets.observeMonthlyOverall(),
        demo.observeActive(),
    ) { theme, budget, demoActive -> SettingsUiState(theme, budget?.limitMinor, demoActive) }
        .combine(combine(settings.autoRecord, settings.notifyTransactions, settings.notifyBudget) { a, t, b -> Triple(a, t, b) }) { s, (a, t, b) ->
            s.copy(autoRecord = a, notifyTransactions = t, notifyBudget = b)
        }
        .combine(combine(settings.cycle, income.observeSources(), learned.observeCount()) { c, i, l -> Triple(c, i, l) }) { s, (c, i, l) ->
            s.copy(monthStartDay = c.monthStartDay, incomeSources = i, learnedFormats = l)
        }
        .combine(settings.allowedSenders) { s, senders -> s.copy(allowedSenders = senders) }
        .combine(combine(settings.dailySummary, settings.weeklySummary, settings.appLock) { d, w, l -> Triple(d, w, l) }) { s, (d, w, l) ->
            s.copy(dailySummary = d, weeklySummary = w, appLock = l)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsUiState())

    private val _wiped = MutableStateFlow(false)
    val wiped: StateFlow<Boolean> = _wiped.asStateFlow()

    fun setTheme(mode: ThemeMode) = viewModelScope.launch { settings.setThemeMode(mode) }
    fun setAutoRecord(on: Boolean) = viewModelScope.launch { settings.setAutoRecord(on) }
    fun setNotifyTransactions(on: Boolean) = viewModelScope.launch { settings.setNotifyTransactions(on) }
    fun setNotifyBudget(on: Boolean) = viewModelScope.launch { settings.setNotifyBudget(on) }
    fun setBudget(minor: Long) = viewModelScope.launch { budgets.setMonthlyOverall(minor, "EGP") }
    fun setMonthStartDay(day: Int) = viewModelScope.launch { settings.setMonthStartDay(day) }
    fun setIncomeAmount(source: IncomeSource, minor: Long) = viewModelScope.launch { income.setAmount(source, minor) }
    fun forgetLearned() = viewModelScope.launch { learned.forgetAll() }
    fun setAllowedSenders(list: String) = viewModelScope.launch { settings.setAllowedSenders(list) }
    fun setDailySummary(on: Boolean) = viewModelScope.launch { settings.setDailySummary(on) }
    fun setWeeklySummary(on: Boolean) = viewModelScope.launch { settings.setWeeklySummary(on) }
    fun setAppLock(on: Boolean) = viewModelScope.launch { settings.setAppLock(on) }

    private val _backup = MutableStateFlow<BackupState>(BackupState.Idle)
    val backupState: StateFlow<BackupState> = _backup.asStateFlow()

    fun backup(uri: android.net.Uri, password: CharArray) = viewModelScope.launch {
        _backup.value = BackupState.Working
        _backup.value = runCatching { BackupState.Saved(backups.export(uri, password).transactions) }.getOrElse { BackupState.Failed }
        password.fill(' ')
    }

    fun restore(uri: android.net.Uri, password: CharArray) = viewModelScope.launch {
        _backup.value = BackupState.Working
        _backup.value = try {
            BackupState.Restored(backups.restore(uri, password).transactions)
        } catch (e: com.cardsense.core.backup.BackupCrypto.WrongPasswordOrDamaged) {
            BackupState.WrongPassword
        } catch (e: Exception) {
            BackupState.Failed
        }
        password.fill(' ')
    }
    fun loadDemo() = viewModelScope.launch { demo.load() }
    fun clearDemo() = viewModelScope.launch { demo.clear() }
    private val _import = MutableStateFlow<ImportState>(ImportState.Idle)
    val importState: StateFlow<ImportState> = _import.asStateFlow()

    /** How far back the next import goes (chosen in the dialog). */
    var importDays: Long = 90

    fun importPast() {
        if (_import.value == ImportState.Running) return
        viewModelScope.launch {
            _import.value = ImportState.Running
            _import.value = runCatching { ImportState.Done(importer.import(days = importDays)) }
                .getOrElse { ImportState.Denied }
        }
    }

    fun importDenied() {
        _import.value = ImportState.Denied
    }

    fun wipeAll() = viewModelScope.launch {
        wiper.wipeAll()
        _wiped.value = true
    }
}

sealed interface ImportState {
    data object Idle : ImportState
    data object Running : ImportState
    data object Denied : ImportState
    data class Done(val summary: SmsInboxImporter.Summary) : ImportState
}

private enum class Language(val tag: String) { SYSTEM(""), EN("en"), AR("ar") }

@Composable
fun SettingsScreen(onOpenBudgets: () -> Unit = {}, vm: SettingsViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val wiped by vm.wiped.collectAsStateWithLifecycle()
    val importState by vm.importState.collectAsStateWithLifecycle()
    val smsOn = rememberReceiveSmsGranted()
    val readSmsLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) vm.importPast() else vm.importDenied()
    }
    val money = rememberMoneyFormatter()
    val context = LocalContext.current
    var editBudget by remember { mutableStateOf(false) }
    var confirmWipe by remember { mutableStateOf(false) }

    LaunchedEffect(wiped) {
        if (wiped) {
            // The DB and key are gone; restart cleanly instead of running on a closed database.
            context.findActivity()?.finishAffinity()
            exitProcess(0)
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().testTag("screen_settings"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            SectionCard(title = stringResource(R.string.settings_budget)) {
                Row(
                    Modifier.fillMaxWidth().clickable { editBudget = true }.padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(R.string.settings_monthly_budget), modifier = Modifier.weight(1f))
                    Text(
                        state.budgetMinor?.let { money(it) } ?: stringResource(R.string.settings_not_set),
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Row(
                    Modifier.fillMaxWidth().clickable(onClick = onOpenBudgets).padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(R.string.settings_all_budgets), modifier = Modifier.weight(1f))
                    Text("›", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleMedium)
                }
            }
        }

        item {
            if (!smsOn) {
                AutoTrackingCard()
            } else {
                SectionCard(title = stringResource(R.string.settings_sms)) {
                    Text(stringResource(R.string.sms_on), color = MaterialTheme.colorScheme.secondary)
                    Spacer(Modifier.height(12.dp))
                    var choosingDays by remember { mutableStateOf(false) }
                    if (choosingDays) {
                        ImportDaysDialog(onDismiss = { choosingDays = false }) { days ->
                            choosingDays = false
                            vm.importDays = days
                            if (context.hasPermission(Manifest.permission.READ_SMS)) vm.importPast()
                            else readSmsLauncher.launch(Manifest.permission.READ_SMS)
                        }
                    }
                    OutlinedButton(
                        onClick = { choosingDays = true },
                        enabled = importState != ImportState.Running,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(if (importState == ImportState.Running) R.string.import_running else R.string.import_past))
                    }
                    when (val st = importState) {
                        is ImportState.Done -> {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                stringResource(R.string.import_result, st.summary.scanned, st.summary.added, st.summary.needsReview, st.summary.duplicates),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        ImportState.Denied -> {
                            Spacer(Modifier.height(8.dp))
                            Text(stringResource(R.string.import_denied), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                        }
                        else -> Unit
                    }
                }
            }
        }

        item {
            SectionCard(title = stringResource(R.string.settings_tracking)) {
                ToggleRow(stringResource(R.string.setting_auto_record), stringResource(R.string.setting_auto_record_help), state.autoRecord, vm::setAutoRecord)
                Spacer(Modifier.height(12.dp))
                var editingSenders by remember { mutableStateOf(false) }
                Row(
                    Modifier.fillMaxWidth().clickable { editingSenders = true }.padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.setting_senders), style = MaterialTheme.typography.bodyLarge)
                        Text(
                            state.allowedSenders.ifBlank { stringResource(R.string.setting_senders_none) },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (state.allowedSenders.isBlank()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                        )
                        Text(stringResource(R.string.setting_senders_help), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if (editingSenders) {
                    SendersDialog(state.allowedSenders, onDismiss = { editingSenders = false }) { vm.setAllowedSenders(it); editingSenders = false }
                }
            }
        }

        item {
            SectionCard(title = stringResource(R.string.settings_pay_cycle)) {
                var pickingDay by remember { mutableStateOf(false) }
                Row(
                    Modifier.fillMaxWidth().clickable { pickingDay = true }.padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.setting_month_start), style = MaterialTheme.typography.bodyLarge)
                        Text(stringResource(R.string.setting_month_start_help), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text(state.monthStartDay.toString(), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                }
                if (pickingDay) {
                    DayPickerDialog(state.monthStartDay, onDismiss = { pickingDay = false }) { vm.setMonthStartDay(it); pickingDay = false }
                }
                if (state.incomeSources.isNotEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    Text(stringResource(R.string.settings_income), style = MaterialTheme.typography.titleSmall)
                    state.incomeSources.forEach { src ->
                        var editing by remember(src.key) { mutableStateOf(false) }
                        Row(
                            Modifier.fillMaxWidth().clickable { editing = true }.padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(src.label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                            Text(
                                src.amountMinor?.let { money(it) } ?: stringResource(R.string.income_set_amount),
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (src.amountMinor == null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        if (editing) {
                            BudgetDialog(src.amountMinor, onDismiss = { editing = false }, title = src.label) { vm.setIncomeAmount(src, it); editing = false }
                        }
                    }
                    Text(stringResource(R.string.settings_income_help), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        item { SecurityAndBackupSection(state, vm) }

        item {
            SectionCard(title = stringResource(R.string.settings_learned)) {
                Text(
                    stringResource(R.string.settings_learned_count, state.learnedFormats),
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (state.learnedFormats > 0) {
                    TextButton(onClick = { vm.forgetLearned() }) { Text(stringResource(R.string.settings_learned_forget)) }
                }
            }
        }

        item {
            SectionCard(title = stringResource(R.string.settings_notifications)) {
                NotificationPermissionCard()
                ToggleRow(stringResource(R.string.setting_notify_txn), stringResource(R.string.setting_notify_txn_help), state.notifyTransactions, vm::setNotifyTransactions)
                Spacer(Modifier.height(8.dp))
                ToggleRow(stringResource(R.string.setting_notify_budget), stringResource(R.string.setting_notify_budget_help), state.notifyBudget, vm::setNotifyBudget)
                Spacer(Modifier.height(8.dp))
                ToggleRow(stringResource(R.string.setting_daily_summary), stringResource(R.string.setting_daily_summary_help), state.dailySummary, vm::setDailySummary)
                Spacer(Modifier.height(8.dp))
                ToggleRow(stringResource(R.string.setting_weekly_summary), stringResource(R.string.setting_weekly_summary_help), state.weeklySummary, vm::setWeeklySummary)
            }
        }

        item {
            SectionCard(title = stringResource(R.string.settings_appearance)) {
                val options = listOf(ThemeMode.DARK to R.string.theme_dark, ThemeMode.LIGHT to R.string.theme_light, ThemeMode.SYSTEM to R.string.theme_system)
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    options.forEachIndexed { i, (mode, label) ->
                        SegmentedButton(
                            selected = state.theme == mode,
                            onClick = { vm.setTheme(mode) },
                            shape = SegmentedButtonDefaults.itemShape(i, options.size),
                        ) { Text(stringResource(label)) }
                    }
                }
            }
        }

        item {
            SectionCard(title = stringResource(R.string.settings_language)) {
                val currentTag = AppCompatDelegate.getApplicationLocales().toLanguageTags()
                val current = Language.entries.firstOrNull { it.tag.isNotEmpty() && currentTag.startsWith(it.tag) } ?: Language.SYSTEM
                val labels = listOf(R.string.lang_system, R.string.lang_en, R.string.lang_ar)
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    Language.entries.forEachIndexed { i, lang ->
                        SegmentedButton(
                            selected = current == lang,
                            onClick = {
                                AppCompatDelegate.setApplicationLocales(
                                    if (lang == Language.SYSTEM) LocaleListCompat.getEmptyLocaleList()
                                    else LocaleListCompat.forLanguageTags(lang.tag)
                                )
                            },
                            shape = SegmentedButtonDefaults.itemShape(i, Language.entries.size),
                        ) { Text(stringResource(labels[i])) }
                    }
                }
            }
        }

        item {
            SectionCard(title = stringResource(R.string.settings_demo)) {
                if (state.demoActive) {
                    OutlinedButton(onClick = { vm.clearDemo() }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.clear_demo)) }
                } else {
                    OutlinedButton(onClick = { vm.loadDemo() }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.load_demo)) }
                }
            }
        }

        item {
            SectionCard(title = stringResource(R.string.settings_privacy)) {
                Text(stringResource(R.string.privacy_note), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(14.dp))
                Button(
                    onClick = { confirmWipe = true },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(stringResource(R.string.delete_all)) }
            }
        }

        item {
            Text(
                stringResource(R.string.version_label, BuildConfig.VERSION_NAME),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    if (editBudget) {
        BudgetDialog(state.budgetMinor, onDismiss = { editBudget = false }) { vm.setBudget(it); editBudget = false }
    }

    if (confirmWipe) {
        AlertDialog(
            onDismissRequest = { confirmWipe = false },
            title = { Text(stringResource(R.string.delete_all)) },
            text = { Text(stringResource(R.string.delete_all_confirm)) },
            confirmButton = {
                TextButton(onClick = { confirmWipe = false; vm.wipeAll() }) {
                    Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { confirmWipe = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun ToggleRow(title: String, help: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(help, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun DayPickerDialog(current: Int, onDismiss: () -> Unit, onPick: (Int) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.setting_month_start)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                (1..28).chunked(7).forEach { week ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        week.forEach { d ->
                            androidx.compose.material3.FilterChip(
                                selected = d == current,
                                onClick = { onPick(d) },
                                label = { Text(d.toString()) },
                            )
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun SendersDialog(current: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var text by remember { mutableStateOf(current) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.setting_senders)) },
        text = {
            Column {
                androidx.compose.material3.OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(6.dp))
                Text(stringResource(R.string.setting_senders_dialog_help), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { TextButton(onClick = { onSave(text) }) { Text(stringResource(R.string.save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** Pick how far back to read the inbox: presets or any number of days (1-3650). */
@Composable
private fun ImportDaysDialog(onDismiss: () -> Unit, onPick: (Long) -> Unit) {
    var custom by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.import_days_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(7L, 30L, 90L, 180L, 365L).chunked(3).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { d ->
                            androidx.compose.material3.FilterChip(
                                selected = false,
                                onClick = { onPick(d) },
                                label = { Text(stringResource(R.string.import_days_n, d.toInt())) },
                            )
                        }
                    }
                }
                androidx.compose.material3.OutlinedTextField(
                    value = custom,
                    onValueChange = { v -> custom = v.filter { it.isDigit() }.take(4) },
                    label = { Text(stringResource(R.string.import_days_custom)) },
                    singleLine = true,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = custom.toLongOrNull()?.let { it in 1..3650 } == true,
                onClick = { custom.toLongOrNull()?.let(onPick) },
            ) { Text(stringResource(R.string.import_past)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun SecurityAndBackupSection(state: SettingsUiState, vm: SettingsViewModel) {
    val context = LocalContext.current
    val backupState by vm.backupState.collectAsStateWithLifecycle()
    var lockError by remember { mutableStateOf(false) }
    var askPasswordFor by remember { mutableStateOf<Pair<Boolean, android.net.Uri>?>(null) } // true = backup
    val createLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        uri?.let { askPasswordFor = true to it }
    }
    val openLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { askPasswordFor = false to it }
    }

    SectionCard(title = stringResource(R.string.settings_security)) {
        ToggleRow(stringResource(R.string.setting_app_lock), stringResource(R.string.setting_app_lock_help), state.appLock) { on ->
            if (on && !com.cardsense.app.security.AppLock.canUse(context)) lockError = true
            else { lockError = false; vm.setAppLock(on) }
        }
        if (lockError) {
            Text(stringResource(R.string.setting_app_lock_unavailable), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
        Spacer(Modifier.height(12.dp))
        Text(stringResource(R.string.backup_help), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = { createLauncher.launch("CardSense-backup-${java.time.LocalDate.now()}.csbackup") },
                enabled = backupState != BackupState.Working,
                modifier = Modifier.weight(1f),
            ) { Text(stringResource(R.string.backup_now)) }
            OutlinedButton(
                onClick = { openLauncher.launch(arrayOf("*/*")) },
                enabled = backupState != BackupState.Working,
                modifier = Modifier.weight(1f),
            ) { Text(stringResource(R.string.backup_restore)) }
        }
        val msg = when (val b = backupState) {
            BackupState.Working -> stringResource(R.string.backup_working)
            is BackupState.Saved -> stringResource(R.string.backup_saved, b.transactions)
            is BackupState.Restored -> stringResource(R.string.backup_restored, b.transactions)
            BackupState.WrongPassword -> stringResource(R.string.backup_wrong_password)
            BackupState.Failed -> stringResource(R.string.backup_failed)
            BackupState.Idle -> null
        }
        msg?.let {
            Spacer(Modifier.height(8.dp))
            Text(
                it,
                style = MaterialTheme.typography.bodySmall,
                color = if (backupState == BackupState.WrongPassword || backupState == BackupState.Failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary,
            )
        }
    }

    askPasswordFor?.let { (isBackup, uri) ->
        PasswordDialog(
            confirm = isBackup,
            onDismiss = { askPasswordFor = null },
        ) { pw ->
            askPasswordFor = null
            if (isBackup) vm.backup(uri, pw) else vm.restore(uri, pw)
        }
    }
}

/** Password for a backup (typed twice) or for restoring one. Never stored. */
@Composable
private fun PasswordDialog(confirm: Boolean, onDismiss: () -> Unit, onDone: (CharArray) -> Unit) {
    var pw by remember { mutableStateOf("") }
    var pw2 by remember { mutableStateOf("") }
    val min = com.cardsense.core.backup.BackupCrypto.MIN_PASSWORD
    val valid = pw.length >= min && (!confirm || pw == pw2)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (confirm) R.string.backup_password_new else R.string.backup_password)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                androidx.compose.material3.OutlinedTextField(
                    value = pw,
                    onValueChange = { pw = it },
                    label = { Text(stringResource(R.string.backup_password)) },
                    singleLine = true,
                    visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (confirm) {
                    androidx.compose.material3.OutlinedTextField(
                        value = pw2,
                        onValueChange = { pw2 = it },
                        label = { Text(stringResource(R.string.backup_password_again)) },
                        singleLine = true,
                        visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Password),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(stringResource(R.string.backup_password_help, min), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        },
        confirmButton = { TextButton(enabled = valid, onClick = { onDone(pw.toCharArray()) }) { Text(stringResource(R.string.ok)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
