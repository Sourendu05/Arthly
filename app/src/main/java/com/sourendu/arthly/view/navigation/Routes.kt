package com.sourendu.arthly.view.navigation

import kotlinx.serialization.Serializable

sealed interface Screen {
    @Serializable
    data object Onboarding : Screen

    @Serializable
    data object Home : Screen

    @Serializable
    data object Budget : Screen

    @Serializable
    data object Transactions : Screen

    @Serializable
    data object Activity : Screen

    @Serializable
    data object Settings : Screen

    /** One ledger row, to view or edit. */
    @Serializable
    data class TransactionDetail(val id: String) : Screen
}
