package com.sourendu.arthly.view.navigation

import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.EventNote
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.PieChart
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.sourendu.arthly.view.components.AddEditBillDialog
import com.sourendu.arthly.view.components.AddGoalDialog
import com.sourendu.arthly.view.components.AddTransactionSheet
import com.sourendu.arthly.view.screens.ActivityScreen
import com.sourendu.arthly.view.screens.BillActions
import com.sourendu.arthly.view.screens.BudgetScreen
import com.sourendu.arthly.view.screens.SettingsActions
import com.sourendu.arthly.view.screens.SettingsScreen
import com.sourendu.arthly.view.screens.TransactionDetailScreen
import com.sourendu.arthly.view.screens.HomeScreen
import com.sourendu.arthly.view.screens.OnboardingScreen
import com.sourendu.arthly.view.screens.SalaryCreditActions
import com.sourendu.arthly.view.screens.TransactionsScreen
import com.sourendu.arthly.viewmodel.ActivityViewModel
import com.sourendu.arthly.viewmodel.AddTransactionViewModel
import com.sourendu.arthly.viewmodel.AppViewModel
import com.sourendu.arthly.viewmodel.BudgetViewModel
import com.sourendu.arthly.viewmodel.HomeViewModel
import com.sourendu.arthly.viewmodel.OnboardingViewModel
import com.sourendu.arthly.viewmodel.SettingsViewModel
import com.sourendu.arthly.viewmodel.TransactionDetailViewModel
import com.sourendu.arthly.viewmodel.TransactionsViewModel
import com.sourendu.arthly.viewmodel.UiEvent

data class BottomNavItem(
    val route: Screen,
    val title: String,
    val icon: ImageVector
)

private const val BILLS_TAB = 0

/** Switches between the bottom-bar tabs, keeping each one's state. */
private fun NavHostController.navigateToTab(route: Screen) {
    navigate(route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppNavigation(
    /** Lets the lock know that leaving for a system screen isn't leaving the app. */
    onBeforeExternalScreen: () -> Unit = {},
    appViewModel: AppViewModel = hiltViewModel(),
    // The sheet and the add dialogs open over the tabs, so their state lives with the host.
    addTransactionViewModel: AddTransactionViewModel = hiltViewModel(),
    hostActivityViewModel: ActivityViewModel = hiltViewModel()
) {
    val navController = rememberNavController()
    val isSetupCompleted by appViewModel.isSetupCompleted.collectAsStateWithLifecycle()
    // Collected here so both are already loaded when a sheet or dialog first opens.
    val addState by addTransactionViewModel.uiState.collectAsStateWithLifecycle()
    val hostActivityState by hostActivityViewModel.uiState.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    var showAddTransactionSheet by remember { mutableStateOf(false) }
    var showAddBillDialog by remember { mutableStateOf(false) }
    var showAddGoalDialog by remember { mutableStateOf(false) }
    var activityTab by rememberSaveable { mutableIntStateOf(BILLS_TAB) }

    LaunchedEffect(Unit) {
        // `collect`, so messages queue behind one another instead of replacing each other.
        appViewModel.events.collect { event ->
            val undoable = event as? UiEvent.TransactionsDeleted
            val result = snackbarHostState.showSnackbar(
                message = event.text,
                actionLabel = if (undoable != null) "Undo" else null,
                duration = SnackbarDuration.Short
            )
            if (result == SnackbarResult.ActionPerformed && undoable != null) {
                appViewModel.undoDelete(undoable.ids)
            }
        }
    }

    if (isSetupCompleted == null) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
        }
        return
    }

    val startDestination: Screen = if (isSetupCompleted == true) Screen.Home else Screen.Onboarding

    // 4 Bottom Navigation Items: Home, Budget, Activity, Transactions (Requirement 2)
    val navItems = listOf(
        BottomNavItem(Screen.Home, "Home", Icons.Default.Home),
        BottomNavItem(Screen.Budget, "Budget", Icons.Default.PieChart),
        BottomNavItem(Screen.Activity, "Activity", Icons.Default.EventNote),
        BottomNavItem(Screen.Transactions, "Transactions", Icons.AutoMirrored.Filled.ReceiptLong)
    )

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = navBackStackEntry?.destination

    // Only the four tabs have the bar and the add button.
    val showBottomBarAndFab = isSetupCompleted == true &&
        navItems.any { currentDestination?.hasRoute(it.route::class) == true }
    val isActivityScreen = currentDestination?.hasRoute(Screen.Activity::class) == true

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            if (showBottomBarAndFab) {
                NavigationBar(
                    containerColor = MaterialTheme.colorScheme.surface,
                    tonalElevation = 8.dp
                ) {
                    navItems.forEach { item ->
                        val isSelected = currentDestination?.hasRoute(item.route::class) == true
                        NavigationBarItem(
                            selected = isSelected,
                            onClick = { if (!isSelected) navController.navigateToTab(item.route) },
                            icon = { Icon(item.icon, contentDescription = item.title) },
                            label = { Text(item.title) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = MaterialTheme.colorScheme.primary,
                                selectedTextColor = MaterialTheme.colorScheme.primary,
                                indicatorColor = MaterialTheme.colorScheme.primaryContainer
                            )
                        )
                    }
                }
            }
        },
        floatingActionButton = {
            if (showBottomBarAndFab) {
                FloatingActionButton(
                    onClick = {
                        when {
                            !isActivityScreen -> showAddTransactionSheet = true
                            activityTab == BILLS_TAB -> showAddBillDialog = true
                            else -> showAddGoalDialog = true
                        }
                    },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ) {
                    Icon(
                        imageVector = Icons.Default.Add,
                        contentDescription = when {
                            !isActivityScreen -> "Add Transaction"
                            activityTab == BILLS_TAB -> "Add Bill"
                            else -> "Add Goal"
                        }
                    )
                }
            }
        }
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = startDestination,
            modifier = Modifier.padding(innerPadding),
            enterTransition = { fadeIn(animationSpec = tween(250)) },
            exitTransition = { fadeOut(animationSpec = tween(200)) },
            popEnterTransition = { fadeIn(animationSpec = tween(250)) },
            popExitTransition = { fadeOut(animationSpec = tween(200)) }
        ) {
            composable<Screen.Onboarding> {
                val viewModel: OnboardingViewModel = hiltViewModel()
                OnboardingScreen(
                    onComplete = { salaryPaise, salaryDay, startDateMillis, onResult ->
                        // Move on only once the cycle really exists.
                        viewModel.complete(salaryPaise, salaryDay, startDateMillis) { success ->
                            onResult(success)
                            if (success) {
                                navController.navigate(Screen.Home) {
                                    popUpTo(Screen.Onboarding) { inclusive = true }
                                }
                            }
                        }
                    }
                )
            }

            composable<Screen.Home> {
                val viewModel: HomeViewModel = hiltViewModel()
                val state by viewModel.uiState.collectAsStateWithLifecycle()
                HomeScreen(
                    homeState = state.home,
                    salary = SalaryCreditActions(
                        plannedSalaryPaise = state.plannedSalaryPaise,
                        funds = state.funds,
                        loadPreview = viewModel::previewSalaryCredit,
                        onCredit = viewModel::creditSalary,
                        onUndo = viewModel::undoSalaryCredit
                    ),
                    bills = BillActions(
                        accounts = state.accounts,
                        onPay = viewModel::payBill,
                        onSkip = viewModel::skipBill,
                        onUnpay = viewModel::unpayBill
                    ),
                    onNavigateToBudget = { navController.navigateToTab(Screen.Budget) },
                    onNavigateToActivity = { navController.navigateToTab(Screen.Activity) },
                    onNavigateToHistory = { navController.navigateToTab(Screen.Transactions) },
                    onOpenTransaction = { navController.navigate(Screen.TransactionDetail(it)) },
                    onOpenSettings = { navController.navigate(Screen.Settings) }
                )
            }

            composable<Screen.Budget> {
                val viewModel: BudgetViewModel = hiltViewModel()
                val state by viewModel.uiState.collectAsStateWithLifecycle()
                BudgetScreen(
                    dashboardState = state.dashboard,
                    plan = state.plan,
                    onRemoveSubcategory = viewModel::removeSubcategory,
                    onSetBudget = viewModel::setBudget,
                    onUpdatePlanSplits = viewModel::updatePlan
                )
            }

            composable<Screen.Activity> {
                val viewModel: ActivityViewModel = hiltViewModel()
                val state by viewModel.uiState.collectAsStateWithLifecycle()
                ActivityScreen(
                    plannedBills = state.bills,
                    funds = state.funds,
                    categories = state.categories,
                    accounts = state.accounts,
                    activeTab = activityTab,
                    onTabChange = { activityTab = it },
                    onPayBill = viewModel::payBill,
                    onSkipBill = viewModel::skipBill,
                    onUnpayBill = viewModel::unpayBill,
                    onEditPlannedBill = viewModel::saveBill,
                    onDeletePlannedBill = viewModel::deleteBill,
                    onDeleteGoal = viewModel::deleteGoal,
                    onEditGoal = viewModel::saveGoal,
                    onToggleGoalPaid = viewModel::setGoalContributed
                )
            }

            composable<Screen.Transactions> {
                val viewModel: TransactionsViewModel = hiltViewModel()
                val state by viewModel.uiState.collectAsStateWithLifecycle()
                TransactionsScreen(
                    state = state,
                    onFilterChange = viewModel::setFilter,
                    onSelectCycle = viewModel::selectCycle,
                    onOpen = { navController.navigate(Screen.TransactionDetail(it)) },
                    onDeleteTransactions = viewModel::delete
                )
            }

            composable<Screen.TransactionDetail> {
                val viewModel: TransactionDetailViewModel = hiltViewModel()
                val state by viewModel.uiState.collectAsStateWithLifecycle()
                val back: () -> Unit = { navController.popBackStack() }
                TransactionDetailScreen(
                    state = state,
                    onSave = { viewModel.save(it, onSaved = back) },
                    onDelete = { viewModel.delete(onDeleted = back) },
                    onBack = back
                )
            }

            composable<Screen.Settings> {
                val viewModel: SettingsViewModel = hiltViewModel()
                val state by viewModel.uiState.collectAsStateWithLifecycle()
                SettingsScreen(
                    state = state,
                    actions = SettingsActions(
                        onSaveSalary = viewModel::saveSalary,
                        onSavePlan = viewModel::savePlan,
                        onAppLock = viewModel::setAppLock,
                        onHideInRecents = viewModel::setHideInRecents,
                        onTheme = viewModel::setThemeMode,
                        onExport = viewModel::export,
                        onBeforeExternalScreen = onBeforeExternalScreen,
                        onMessage = viewModel::message
                    ),
                    onBack = { navController.popBackStack() }
                )
            }
        }
    }

    // Add Transaction Sheet (Home, Budget, Transactions tabs)
    if (showAddTransactionSheet) {
        AddTransactionSheet(
            data = addState,
            onDismiss = { showAddTransactionSheet = false },
            onAddNewSubcategory = addTransactionViewModel::createSubcategory,
            onSave = addTransactionViewModel::save
        )
    }

    // Add Bill Dialog (Context-Aware FAB on Activity -> Planned Bills tab)
    if (showAddBillDialog) {
        AddEditBillDialog(
            categories = hostActivityState.categories,
            onDismiss = { showAddBillDialog = false },
            onSave = hostActivityViewModel::saveBill
        )
    }

    // Add Goal Dialog (Context-Aware FAB on Activity -> Funds & Goals tab)
    if (showAddGoalDialog) {
        AddGoalDialog(
            categories = hostActivityState.categories,
            onDismiss = { showAddGoalDialog = false },
            onSave = hostActivityViewModel::saveGoal
        )
    }
}
