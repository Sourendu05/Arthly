package com.sourendu.arthly.viewmodel

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.sourendu.arthly.model.domain.AppSettings
import com.sourendu.arthly.model.domain.LockPolicy
import com.sourendu.arthly.model.domain.SettingsStore
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

/** Holds whether the app is unlocked. It survives rotation but not a new process. */
@HiltViewModel
class LockViewModel @Inject constructor(store: SettingsStore) : ViewModel() {

    /** Null until the preferences are read, so nothing is shown before we know whether to lock. */
    val settings: StateFlow<AppSettings?> =
        store.settings.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val policy = LockPolicy()

    var isUnlocked by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    /** Called before opening a system screen, such as the file picker, that we expect to return from. */
    fun expectResult() = policy.expectResult()

    fun onLeft(elapsedMillis: Long) = policy.onLeft(elapsedMillis)

    fun onReturned(elapsedMillis: Long) {
        policy.onReturned(elapsedMillis)
        isUnlocked = policy.isUnlocked
    }

    fun onUnlocked() {
        policy.onUnlocked()
        error = null
        isUnlocked = true
    }

    fun onUnlockFailed(message: String) {
        error = message
    }
}
