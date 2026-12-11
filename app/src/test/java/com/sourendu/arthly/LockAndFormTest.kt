package com.sourendu.arthly

import com.google.common.truth.Truth.assertThat
import com.sourendu.arthly.model.domain.Account
import com.sourendu.arthly.model.domain.AccountType
import com.sourendu.arthly.model.domain.LockPolicy
import com.sourendu.arthly.model.domain.TransactionStatus
import com.sourendu.arthly.model.domain.TransactionType
import com.sourendu.arthly.view.components.TransactionFormData
import com.sourendu.arthly.view.components.TransactionFormState
import org.junit.Test

class LockAndFormTest {

    @Test
    fun lock_returnsAfterTheTimeout_butAllowsLongerForTheFilePicker() {
        val lock = LockPolicy()
        lock.onUnlocked()

        lock.onLeft(0L)
        lock.onReturned(29_000L)
        assertThat(lock.isUnlocked).isTrue()

        lock.expectResult()
        lock.onLeft(100_000L)
        lock.onReturned(160_000L)
        assertThat(lock.isUnlocked).isTrue()

        // The longer allowance was for that one trip only.
        lock.onLeft(200_000L)
        lock.onReturned(230_000L)
        assertThat(lock.isUnlocked).isFalse()
    }

    @Test
    fun form_picksUpAccountsThatLoadAfterItOpened() {
        val form = TransactionFormState(
            TransactionType.INCOME, "12.50", null, null, null, null, "", 0L, TransactionStatus.PAID
        )
        assertThat(form.draft(TransactionFormData())).isNull()

        val data = TransactionFormData(accounts = listOf(Account("a", "UPI", AccountType.UPI)))
        val draft = checkNotNull(form.draft(data))
        assertThat(draft.amountPaise).isEqualTo(1_250L)
        assertThat(draft.accountId).isEqualTo("a")
    }
}
