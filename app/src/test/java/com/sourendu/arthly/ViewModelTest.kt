package com.sourendu.arthly

import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import com.sourendu.arthly.model.domain.TransactionType
import com.sourendu.arthly.model.domain.repository.LedgerRepository
import com.sourendu.arthly.model.domain.usecase.CreditSalary
import com.sourendu.arthly.model.domain.usecase.DeleteTransactions
import com.sourendu.arthly.model.domain.usecase.RestoreTransactions
import com.sourendu.arthly.model.domain.usecase.SeedDefaults
import com.sourendu.arthly.model.domain.usecase.SetBillPaid
import com.sourendu.arthly.model.domain.usecase.SkipBill
import com.sourendu.arthly.model.repository.AccountRepositoryImpl
import com.sourendu.arthly.model.domain.usecase.UndoSalaryCredit
import com.sourendu.arthly.viewmodel.AppViewModel
import com.sourendu.arthly.viewmodel.HomeUiState
import com.sourendu.arthly.viewmodel.HomeViewModel
import com.sourendu.arthly.viewmodel.TransactionsViewModel
import com.sourendu.arthly.viewmodel.UiEvent
import com.sourendu.arthly.viewmodel.UiEventBus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test

/** Screen state and the one-off events, over a real in-memory ledger. */
@OptIn(ExperimentalCoroutinesApi::class)
class ViewModelTest : LedgerTestBase() {

    private val bus = UiEventBus()

    @Before
    fun useTestMainDispatcher() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun restoreMainDispatcher() = Dispatchers.resetMain()

    private fun homeViewModel() = HomeViewModel(
        repo.cycles, repo.plan, repo.funds, AccountRepositoryImpl(db),
        CreditSalary(repo.cycles), UndoSalaryCredit(repo.cycles), SetBillPaid(repo.bills), SkipBill(repo.bills), bus
    )

    private fun transactionsViewModel() = TransactionsViewModel(repo.ledger, DeleteTransactions(repo.ledger), bus)

    @Test
    fun home_goesFromNoCycleToReady() = runTest {
        repo.ensureSeeded()

        homeViewModel().uiState.test {
            var state = awaitItem()
            while (state.home == HomeUiState.Loading) state = awaitItem()
            assertThat(state.home).isEqualTo(HomeUiState.NoCycle)

            onboard()

            while (state.home !is HomeUiState.Ready || state.plannedSalaryPaise == 0L) state = awaitItem()
            assertThat(state.home.let { it as? HomeUiState.Ready }?.dashboard?.salaryIncomePaise).isEqualTo(SALARY)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun aRefusedWrite_reachesTheSnackbarInsteadOfCrashing() = runTest {
        onboard()

        bus.events.test {
            homeViewModel().creditSalary(0L, null, emptySet())

            assertThat(awaitItem()).isEqualTo(UiEvent.Message("Salary must be greater than zero."))
        }
    }

    @Test
    fun anUnexpectedFailure_isReported_notThrown() = runTest {
        onboard()
        val brokenLedger = object : LedgerRepository by repo.ledger {
            override suspend fun deleteTransactions(ids: Set<String>): Set<String> = error("disk full")
        }
        val viewModel = TransactionsViewModel(brokenLedger, DeleteTransactions(brokenLedger), bus)

        bus.events.test {
            viewModel.delete(repo.getAllTransactions().first())

            assertThat(awaitItem()).isEqualTo(UiEvent.Message(UiEventBus.FAILURE_MESSAGE))
        }
    }

    @Test
    fun deleting_offersUndoForExactlyWhatWasDeleted_andUndoRestoresIt() = runTest {
        onboard()
        val expense = add(TransactionType.EXPENSE, 10_000L)
        val viewModel = transactionsViewModel()

        viewModel.uiState.test {
            var state = awaitItem()
            while (state.transactions.size != 2) state = awaitItem()

            bus.events.test {
                viewModel.delete(state.transactions) // the expense and the protected salary row

                val event = awaitItem() as UiEvent.TransactionsDeleted
                assertThat(event.ids).containsExactly(expense)
                assertThat(event.text).isEqualTo("1 deleted. 1 salary or bill entries were kept.")

                val app = AppViewModel(repo.plan, SeedDefaults(repo.cycles), RestoreTransactions(repo.ledger), bus)
                app.undoDelete(event.ids)

                assertThat(awaitItem()).isEqualTo(UiEvent.Message("Restored."))
            }

            while (state.transactions.size != 2) state = awaitItem()
            assertThat(state.transactions.map { it.id }).contains(expense)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun messages_queueInOrder_ratherThanReplacingEachOther() = runTest {
        bus.message("first")
        bus.message("second")

        bus.events.test {
            assertThat(awaitItem().text).isEqualTo("first")
            assertThat(awaitItem().text).isEqualTo("second")
        }
    }

    @Test
    fun searchAndCategory_filterTheHistory() = runTest {
        onboard()
        repo.addTransaction(TransactionType.EXPENSE, 10_000L, OTHER_SUB, UPI, note = "Chai with Asha")
        val viewModel = transactionsViewModel()

        viewModel.uiState.test {
            var state = awaitItem()
            while (state.transactions.size != 2) state = awaitItem()

            viewModel.setSearchQuery("chai")
            while (state.filter.query != "chai") state = awaitItem()

            assertThat(state.transactions.map { it.note }).containsExactly("Chai with Asha")
            cancelAndIgnoreRemainingEvents()
        }
    }
}
