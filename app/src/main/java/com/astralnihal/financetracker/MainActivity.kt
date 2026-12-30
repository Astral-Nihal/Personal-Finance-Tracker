package com.astralnihal.financetracker

import android.Manifest.permission.RECEIVE_SMS
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.provider.Telephony.Sms.Intents.SMS_RECEIVED_ACTION
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay

private enum class TestState(val message: String) {
    Ready("Ready to test"),
    Waiting("Waiting for an SMS"),
    Received("SMS received successfully"),
    Denied("SMS permission denied. You can enable it in Settings under Apps → Finance Tracker → Permissions."),
    Expired("No SMS arrived in five minutes. Check that the sender used SMS instead of RCS.")
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme(colorScheme = lightColorScheme(
                primary = green, secondaryContainer = Color(0xFFCBECDD),
                onSecondaryContainer = green, surface = Color.White,
                surfaceContainer = Color.White, outline = Color(0xFF71857C)
            )) {
                Surface(Modifier.fillMaxSize()) {
                    val ledger = remember { FinanceDb.open(applicationContext).ledger() }
                    Tracker(ledger) { SmsTest(this) }
                }
            }
        }
    }
}

@Composable
private fun SmsTest(context: Context) {
    var state by rememberSaveable { mutableStateOf(TestState.Ready) }
    var deadline by rememberSaveable { mutableLongStateOf(0L) }
    val permission = rememberLauncherForActivityResult(RequestPermission()) { granted ->
        if (granted) deadline = System.currentTimeMillis() + 300_000
        state = if (granted) TestState.Waiting else TestState.Denied
    }
    val waiting = state == TestState.Waiting
    if (waiting) {
        LaunchedEffect(deadline) {
            delay(deadline - System.currentTimeMillis())
            state = TestState.Expired
        }
        DisposableEffect(context) {
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    if (intent.action == SMS_RECEIVED_ACTION && System.currentTimeMillis() < deadline) {
                        state = TestState.Received
                    }
                }
            }
            ContextCompat.registerReceiver(
                context, receiver, IntentFilter(SMS_RECEIVED_ACTION),
                android.Manifest.permission.BROADCAST_SMS, null, ContextCompat.RECEIVER_EXPORTED
            )
            onDispose { context.unregisterReceiver(receiver) }
        }
    }
    Column(
        Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        Text("FINANCE TRACKER", color = MaterialTheme.colorScheme.primary,
            style = MaterialTheme.typography.labelLarge)
        Text("Test SMS reception", style = MaterialTheme.typography.headlineLarge)
        Text("Allow incoming SMS, then keep this screen open and have someone send a regular text within five minutes. Any SMS works. No bank payment is needed.")
        Card(Modifier.fillMaxWidth()) {
            Text(state.message, Modifier.padding(20.dp), style = MaterialTheme.typography.titleMedium)
        }
        Button(
            onClick = {
                if (waiting) state = TestState.Ready else permission.launch(RECEIVE_SMS)
            },
            modifier = Modifier.fillMaxWidth()
        ) { Text(if (waiting) "Stop test" else "Start test") }
        Text("The test ends after one SMS. It never opens your inbox or saves the sender or message. Android keeps the permission until you revoke it in Settings.",
            style = MaterialTheme.typography.bodyMedium)
    }
}
