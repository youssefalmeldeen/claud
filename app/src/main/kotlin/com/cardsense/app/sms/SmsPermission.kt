package com.cardsense.app.sms

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.cardsense.app.R
import com.cardsense.app.ui.common.SectionCard

fun Context.hasPermission(permission: String): Boolean =
    ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

/** Whether live SMS tracking is allowed; re-checked every time the screen resumes. */
@Composable
fun rememberReceiveSmsGranted(): Boolean {
    val context = LocalContext.current
    var granted by remember { mutableStateOf(context.hasPermission(Manifest.permission.RECEIVE_SMS)) }
    LifecycleResumeEffect(Unit) {
        granted = context.hasPermission(Manifest.permission.RECEIVE_SMS)
        onPauseOrDispose { }
    }
    return granted
}

/**
 * Explains why SMS access is needed before the system dialog appears, and shows how
 * to recover if it was denied (including Android's "restricted settings" for
 * sideloaded apps).
 */
@Composable
fun AutoTrackingCard(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var denied by remember { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        denied = !ok
    }
    if (rememberReceiveSmsGranted()) return

    SectionCard(modifier = modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Sms, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
            Spacer(Modifier.width(10.dp))
            Text(stringResource(R.string.sms_title), style = MaterialTheme.typography.titleMedium)
        }
        Spacer(Modifier.height(8.dp))
        Text(stringResource(R.string.sms_body), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (denied && !context.hasPermission(Manifest.permission.RECEIVE_SMS)) {
            Spacer(Modifier.height(8.dp))
            Text(stringResource(R.string.sms_denied), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
        Spacer(Modifier.height(12.dp))
        Button(onClick = { launcher.launch(Manifest.permission.RECEIVE_SMS) }) { Text(stringResource(R.string.sms_enable)) }
    }
}
