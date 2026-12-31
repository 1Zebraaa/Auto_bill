package com.autobill.app

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.autobill.app.notification.BillAlertNotifier
import com.autobill.app.ui.AutoBillViewModel
import com.autobill.app.ui.Period
import com.autobill.app.ui.Tab
import com.autobill.app.ui.components.CungenFloatingBottomBar
import com.autobill.app.ui.components.RecordEditorSheet
import com.autobill.app.ui.screens.ImportScreen
import com.autobill.app.ui.screens.LedgerScreen
import com.autobill.app.ui.screens.PendingScreen
import com.autobill.app.ui.screens.SettingsScreen
import com.autobill.app.ui.theme.CungenTheme
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

class MainActivity : ComponentActivity() {
    private val model by viewModels<AutoBillViewModel>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) handleIntent(intent)
        setContent {
            CungenTheme { BillHome() }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    @Suppress("DEPRECATION")
    private fun handleIntent(intent: Intent) {
        if (intent.type?.startsWith("image/") == true &&
            (intent.action == Intent.ACTION_SEND || intent.action == Intent.ACTION_SEND_MULTIPLE)
        ) {
            val streams = if (intent.action == Intent.ACTION_SEND_MULTIPLE) {
                intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM).orEmpty()
            } else listOfNotNull(intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM))
            val images = streams.ifEmpty {
                val clip = intent.clipData
                (0 until (clip?.itemCount ?: 0)).mapNotNull { clip?.getItemAt(it)?.uri }
            }
            model.enqueueImages(images)
        } else if (intent.hasExtra(BillAlertNotifier.EXTRA_OPEN_RECORD_ID)) {
            model.openNotification(
                intent.getLongExtra(BillAlertNotifier.EXTRA_OPEN_RECORD_ID, 0L),
                intent.getStringExtra(BillAlertNotifier.EXTRA_OPEN_MODE) == BillAlertNotifier.MODE_SCREENSHOT_GUIDE
            )
        } else if (intent.action == "$packageName.OPEN_BILL") {
            model.openLedger(Period.YESTERDAY)
        }
    }

    @Composable
    private fun BillHome() {
        val darkHeader = model.tab == Tab.PENDING || isSystemInDarkTheme()
        LaunchedEffect(darkHeader) {
            val clear = android.graphics.Color.TRANSPARENT
            enableEdgeToEdge(
                statusBarStyle = if (darkHeader) SystemBarStyle.dark(clear) else SystemBarStyle.light(clear, clear)
            )
        }
        LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { model.refreshPermissions(this) }
        var denied by rememberSaveable { mutableStateOf(false) }
        val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
            model.refreshPermissions(this)
            denied = !it
        }
        var explain by rememberSaveable { mutableStateOf(false) }
        val requestNotifications = {
            if (Build.VERSION.SDK_INT >= 33 && !model.notificationsEnabled) explain = true
            else openNotificationSettings()
        }
        val openListener = { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
        val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            if (uri != null) model.enqueueImages(listOf(uri))
        }
        val pick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
        val csv = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
            if (uri != null) model.exportCsv(this, uri)
        }
        val export = { csv.launch("Auto_Bill-${model.today}.csv") }
        val rawLog = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/x-ndjson")) { uri ->
            uri?.let { model.exportRawNotificationLog(this, it) }
        }
        val exportRawLog = {
            val timestamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmm", Locale.ROOT))
            rawLog.launch("auto_bill_raw_log_$timestamp.jsonl")
        }
        val host = remember { SnackbarHostState() }
        LaunchedEffect(host) { model.messages.collect { host.showSnackbar(it) } }
        val holder = rememberSaveableStateHolder()
        val keyboard = WindowInsets.ime.getBottom(LocalDensity.current) > 0
        BackHandler(enabled = model.tab != Tab.PENDING && model.editor == null) { model.tab = Tab.PENDING }
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Box(Modifier.fillMaxSize().imePadding()) {
                holder.SaveableStateProvider(model.tab.name) {
                    when (model.tab) {
                        Tab.PENDING -> PendingScreen(model, pick, openListener, requestNotifications)
                        Tab.LEDGER -> LedgerScreen(model, export)
                        Tab.IMPORT -> ImportScreen(model, pick)
                        Tab.SETTINGS -> SettingsScreen(model, export, exportRawLog, openListener, requestNotifications)
                    }
                }
                if (!keyboard) {
                    Box(Modifier.align(Alignment.BottomCenter)) {
                        CungenFloatingBottomBar(model.tab, model.outstandingCount, { model.tab = it }) {
                            model.showEditor()
                        }
                    }
                }
                SnackbarHost(
                    host, Modifier.align(Alignment.BottomCenter).navigationBarsPadding()
                        .padding(bottom = if (keyboard) 8.dp else 85.dp)
                )
            }
        }
        model.editor?.let { target ->
            key(target.record?.id, target.guide) { RecordEditorSheet(model, target) }
        }
        if (explain) {
            AlertDialog(
                onDismissRequest = { explain = false },
                title = { Text("允许发送记账提醒？") },
                text = { Text("支付后可直接在通知栏回复用途，也能收到昨日汇总。关闭提醒后，已采集的记录仍会保存在待办。") },
                confirmButton = {
                    TextButton(onClick = {
                        explain = false
                        if (denied) openNotificationSettings()
                        else permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }) { Text(if (denied) "去系统设置" else "继续") }
                },
                dismissButton = { TextButton(onClick = { explain = false }) { Text("暂不开启") } }
            )
        }
    }

    private fun openNotificationSettings() {
        startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
    }
}
