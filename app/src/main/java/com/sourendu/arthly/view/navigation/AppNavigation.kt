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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.sourendu.arthly.view.components.AddEditBillDialog
import com.sourendu.arthly.view.components.AddGoalDialog
import com.sourendu.arthly.view.components.AddTransactionSheet
import com.sourendu.arthly.view.screens.ActivityScreen
import com.sourendu.arthly.view.screens.BudgetScreen
import com.sourendu.arthly.view.screens.HomeScreen
import com.sourendu.arthly.view.screens.SalaryCreditActions
import com.sourendu.arthly.view.screens.OnboardingScreen
import com.sourendu.arthly.view.screens.TransactionsScreen
import com.sourendu.arthly.viewmodel.ArthlyViewModel
import kotlinx.coroutines.flow.collectLatest

data class BottomNavItem(
    val route: Screen,
    val title: String,
    val icon: ImageVector
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppNavigation(viewModel: ArthlyViewModel = hiltViewModel()) {
    val navController = rememberNavController()
    val isSetupCompleted by viewModel.isSetupCompleted.collectAsState()
    val dashboardState by viewModel.dashboardState.collectAsState()
    val homeState by viewModel.homeState.collectAsState()
    val plan by viewModel.plan.collectAsState()
    val filteredTransactions by viewModel.filteredTransactions.collectAsState()
    val plannedBills by viewModel.plannedItems.collectAsState()
    val funds by viewModel.funds.collectAsState()
    val accounts by viewModel.accounts.collectAsState()
    val searchQuery by viewModel.searchQuery.collectAsState()
    val selectedCatFilter by viewModel.selectedFilterCategory.collectAsState()
    val activityTab by viewModel.activityTabIndex.collectAsState()

    val snackbarHostState = remember { SnackbarHostState() }
    var showAddTransactionSheet by remember { mutableStateOf(false) }
    var showAddBillDialog by remember { mutableStateOf(false) }
    var showAddGoalDialog by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        viewModel.snackbarMessage.collectLatest { message ->
            val result = snackbarHostState.showSnackbar(
                message = message,
                // Only a delete offers Undo; other messages may mention the word.
                actionLabel = if (message.endsWith(ArthlyViewModel.UNDO_HINT)) "Undo" else null,
                duration = SnackbarDuration.Short
            )
            if (result == SnackbarResult.ActionPerformed) {
                viewModel.undoDelete()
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

    val isOnboarding = currentDestination?.hasRoute(Screen.Onboarding::class) == true
    val showBottomBarAndFab = isSetupCompleted == true && !isOnboarding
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
                            onClick = {
                                if (!isSelected) {
                                    navController.navigate(item.route) {
                                        popUpTo(navController.graph.findStartDestination().id) {
                                            saveState = true
                                        }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                }
                            },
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
                        if (isActivityScreen) {
                            if (activityTab == 0) {
                                showAddBillDialog = true
                            } else {
                                showAddGoalDialog = true
                            }
                        } else {
                            showAddTransactionSheet = true
                        }
                    },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ) {
                    Icon(
                        imageVector = Icons.Default.Add,
                        contentDescription = if (isActivityScreen) {
                            if (activityTab == 0) "Add Bill" else "Add Goal"
                        } else "Add Transaction"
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
                OnboardingScreen(
                    onComplete = { salaryPaise, salaryDay, startDateMillis, onResult ->
                        // Move on only once the cycle really exists.
                        viewModel.completeOnboarding(salaryPaise, salaryDay, startDateMillis) { success ->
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
                HomeScreen(
                    homeState = homeState,
                    salary = SalaryCreditActions(
                        plannedSalaryPaise = plan?.monthlySalaryPaise ?: 0L,
                        // From the funds list, which exists even when no cycle is open.
                        funds = funds,
                        loadPreview = { amount, date -> viewModel.previewSalaryCredit(amount, date) },
                        onCredit = { amount, date, fundIds -> viewModel.creditSalary(amount, date, fundIds) },
                        onUndo = { viewModel.undoSalaryCredit() }
                    ),
                    onMarkBillPaid = { billId ->
                        viewModel.markBillPaid(billId)
                    },
                    onMarkBillUnpaid = { billId ->
                        viewModel.markBillUnpaid(billId)
                    },
                    onNavigateToBudget = {
                        navController.navigate(Screen.Budget) {
                            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                            launchSingleTop = true
                            restoreState = true
                        }
                    },
                    onNavigateToActivity = {
                        navController.navigate(Screen.Activity) {
                            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                            launchSingleTop = true
                            restoreState = true
                        }
                    }
                )
            }

            composable<Screen.Budget> {
                BudgetScreen(
                    dashboardState = dashboardState,
                    plan = plan,
                    onRemoveSubcategory = { subId ->
                        viewModel.removeSubcategory(subId)
                    },
                    onUpdatePlanSplits = { newSplits, applyNow ->
                        viewModel.updatePlanCategorySplits(newSplits, applyNow)
                    }
                )
            }

            composable<Screen.Activity> {
                val categories = dashboardState?.categories ?: emptyList()
                ActivityScreen(
                    plannedBills = plannedBills,
                    funds = funds,
                    categories = categories,
                    activeTab = activityTab,
                    onTabChange = { viewModel.setActivityTabIndex(it) },
                    onToggleBillPaid = { billId, isPaid ->
                        if (isPaid) viewModel.markBillPaid(billId) else viewModel.markBillUnpaid(billId)
                    },
                    onEditPlannedBill = { id, catKey, name, amount, day ->
                        if (id != null) {
                            viewModel.updatePlannedBillDirect(id, catKey, name, amount, day)
                        } else {
                            viewModel.addPlannedBillDirect(catKey, name, amount, day)
                        }
                    },
                    onDeletePlannedBill = { billId ->
                        viewModel.deletePlannedItem(billId)
                    },
                    onDeleteGoal = { fundId ->
                        viewModel.removeGoalOrReserve(fundId)
                    },
                    onEditGoal = { id, catKey, name, monthly, target ->
                        if (id != null) {
                            viewModel.updateGoalDirect(id, catKey, name, monthly, target)
                        } else {
                            viewModel.addGoalDirect(catKey, name, monthly, target)
                        }
                    },
                    onToggleGoalPaid = { fundId, isPaid ->
                        if (isPaid) viewModel.markGoalPaid(fundId) else viewModel.markGoalUnpaid(fundId)
                    }
                )
            }

            composable<Screen.Transactions> {
                TransactionsScreen(
                    transactions = filteredTransactions,
                    searchQuery = searchQuery,
                    onSearchQueryChange = { viewModel.setSearchQuery(it) },
                    selectedCategory = selectedCatFilter,
                    onCategoryFilterChange = { viewModel.setFilterCategory(it) },
                    onDeleteTransactions = { viewModel.deleteTransactions(it) }
                )
            }
        }
    }

    val categories = dashboardState?.categories ?: emptyList()

    // Add Transaction Sheet (Home, Budget, Transactions tabs)
    if (showAddTransactionSheet) {
        AddTransactionSheet(
            categories = categories,
            accounts = accounts,
            funds = funds,
            earliestDateMillis = dashboardState?.startDateMillis ?: 0L,
            onDismiss = { showAddTransactionSheet = false },
            onAddNewSubcategory = { catKey, name, allocatedPaise, onCreated ->
                viewModel.addSubcategory(
                    categoryKey = catKey,
                    name = name,
                    allocatedPaise = allocatedPaise,
                    isRecurring = false,
                    onCreated = onCreated
                )
            },
            onSaveTransaction = { type, amount, subId, accId, status, note, fundId, dateMillis ->
                viewModel.addTransaction(
                    type = type,
                    amountPaise = amount,
                    subcategoryId = subId,
                    accountId = accId,
                    status = status,
                    dateMillis = dateMillis,
                    note = note,
                    fundingSourceId = fundId
                )
            }
        )
    }

    // Add Bill Dialog (Context-Aware FAB on Activity -> Planned Bills tab)
    if (showAddBillDialog) {
        AddEditBillDialog(
            categories = categories,
            onDismiss = { showAddBillDialog = false },
            onSave = { id, catKey, name, amountPaise, day ->
                if (id != null) {
                    viewModel.updatePlannedBillDirect(id, catKey, name, amountPaise, day)
                } else {
                    viewModel.addPlannedBillDirect(catKey, name, amountPaise, day)
                }
            }
        )
    }

    // Add Goal Dialog (Context-Aware FAB on Activity -> Funds & Goals tab)
    if (showAddGoalDialog) {
        AddGoalDialog(
            categories = categories,
            onDismiss = { showAddGoalDialog = false },
            onSave = { id, catKey, name, monthlyAmountPaise, targetAmountPaise ->
                if (id != null) {
                    viewModel.updateGoalDirect(id, catKey, name, monthlyAmountPaise, targetAmountPaise)
                } else {
                    viewModel.addGoalDirect(catKey, name, monthlyAmountPaise, targetAmountPaise)
                }
            }
        )
    }
}
