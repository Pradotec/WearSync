package com.pradotec.wearsync.ui

import android.app.KeyguardManager
import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import com.pradotec.wearsync.R
import com.pradotec.wearsync.WatchState
import kotlinx.coroutines.delay

/** Second factors, computed here. They are worth a password: nothing shows on a watch that anyone can open. */
@Composable
internal fun LoginCodesScreen(state: WatchState) {
    val context = LocalContext.current
    val window = LocalActivity.current?.window
    DisposableEffect(window) {
        window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE) // no screenshots, no recent apps
        onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }
    val keyguard = context.getSystemService(KeyguardManager::class.java)
    // The lock is asked for again each second: it may be set or removed meanwhile.
    val moment by produceState(System.currentTimeMillis() to keyguard.isDeviceSecure) {
        while (true) {
            value = System.currentTimeMillis() to keyguard.isDeviceSecure
            delay(1_000 - System.currentTimeMillis() % 1_000)
        }
    }
    val (now, locked) = moment
    ListScreen(R.string.login_codes) {
        when {
            state.loginCodes.isEmpty() -> empty(R.drawable.ic_key, null, R.string.no_login_codes)
            !locked -> empty(R.drawable.ic_lock, null, R.string.login_codes_need_lock)
            else -> items(state.loginCodes) { code ->
                val left = (code.remainingMs(now) + 999) / 1_000
                Column(bare().padding(vertical = 5.dp).semantics(mergeDescendants = true) {}, horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(code.issuer.ifBlank { code.account }, maxLines = 1, style = MaterialTheme.typography.labelMedium)
                    Text(code.at(now).chunked(3).joinToString(" "), color = if (left <= 5) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.displaySmall)
                    Text(stringResource(R.string.seconds_left, left), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}
