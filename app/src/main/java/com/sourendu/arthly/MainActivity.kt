package com.sourendu.arthly

import android.graphics.Color
import android.os.Bundle
import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sourendu.arthly.model.domain.AppSettings
import com.sourendu.arthly.model.domain.ThemeMode
import com.sourendu.arthly.ui.theme.ArthlyTheme
import com.sourendu.arthly.view.lock.DeviceAuth
import com.sourendu.arthly.view.lock.LockScreen
import com.sourendu.arthly.view.navigation.AppNavigation
import com.sourendu.arthly.viewmodel.LockViewModel
import dagger.hilt.android.AndroidEntryPoint

/** A [FragmentActivity] because the biometric prompt needs one. */
@AndroidEntryPoint
class MainActivity : FragmentActivity() {

    private val lockViewModel: LockViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val settings by lockViewModel.settings.collectAsStateWithLifecycle()
            ArthlyContent(settings)
        }
    }

    override fun onStart() {
        super.onStart()
        lockViewModel.onReturned(SystemClock.elapsedRealtime())
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) lockViewModel.onLeft(SystemClock.elapsedRealtime())
    }

    @Composable
    private fun ArthlyContent(settings: AppSettings?) {
        val darkTheme = when (settings?.themeMode) {
            ThemeMode.LIGHT -> false
            ThemeMode.DARK -> true
            else -> isSystemInDarkTheme()
        }
        // The system bar icons follow the app's theme, which may differ from the phone's.
        DisposableEffect(darkTheme) {
            val style = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { darkTheme }
            enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            onDispose {}
        }
        LaunchedEffect(settings?.hideInRecents) {
            if (settings?.hideInRecents == true) {
                window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            } else {
                window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
        }

        ArthlyTheme(darkTheme = darkTheme) {
            // Keeps the open screen while the lock is showing in its place.
            val stateHolder = rememberSaveableStateHolder()
            // A phone whose screen lock was removed must not be locked out of its own data.
            val locked = settings?.isAppLockEnabled == true && !lockViewModel.isUnlocked &&
                DeviceAuth.isAvailable(this)
            when {
                settings == null -> Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {}
                locked -> {
                    LaunchedEffect(Unit) { unlock() }
                    LockScreen(error = lockViewModel.error, onUnlock = ::unlock)
                }
                else -> {
                    // Whoever got this far may use the app; leaving it starts the timeout. This also
                    // covers turning the lock on later, which shouldn't lock you out on the spot.
                    LaunchedEffect(lockViewModel.isUnlocked) {
                        if (!lockViewModel.isUnlocked) lockViewModel.onUnlocked()
                    }
                    stateHolder.SaveableStateProvider("app") {
                        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                            AppNavigation(onBeforeExternalScreen = lockViewModel::expectResult)
                        }
                    }
                }
            }
        }
    }

    private fun unlock() {
        DeviceAuth.prompt(
            activity = this,
            title = "Unlock Arthly",
            onSuccess = lockViewModel::onUnlocked,
            onError = lockViewModel::onUnlockFailed
        )
    }
}
