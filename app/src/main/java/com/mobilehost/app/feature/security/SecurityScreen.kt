package com.mobilehost.app.feature.security

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mobilehost.app.core.database.AuditDao
import com.mobilehost.app.core.database.AuditEventEntity
import com.mobilehost.app.ui.components.InfoCard
import com.mobilehost.app.ui.components.ScreenTopBar
import com.mobilehost.app.ui.theme.Dimens
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject

/** Security Center: the standing security posture + the real audit trail. */
@HiltViewModel
class SecurityViewModel @Inject constructor(
    auditDao: AuditDao
) : ViewModel() {
    val auditEvents: StateFlow<List<AuditEventEntity>> = auditDao.observeRecent(50)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
}

@Composable
fun SecurityScreen(
    onBack: () -> Unit,
    viewModel: SecurityViewModel = hiltViewModel()
) {
    val events by viewModel.auditEvents.collectAsState()
    val format = remember { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US) }

    Column(Modifier.fillMaxSize()) {
        ScreenTopBar("Security Center", onBack)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            InfoCard("Security posture (always on)") {
                Text("• No management interface is exposed on any network interface.")
                Spacer(Modifier.height(Dimens.Space8))
                Text("• Hosted files are served only from each project's own document root; config, credentials, backups and logs are never web-accessible.")
                Spacer(Modifier.height(Dimens.Space8))
                Text("• ZIP imports are validated against path traversal and size bombs before extraction, and every extracted file is containment-checked inside the project folder.")
                Spacer(Modifier.height(Dimens.Space8))
                Text("• Gateway credentials will be stored with Android Keystore encryption — never in plain text, never in source code.")
                Spacer(Modifier.height(Dimens.Space8))
                Text("• Secrets are redacted from logs automatically.")
                Spacer(Modifier.height(Dimens.Space8))
                Text("• Hosted apps share this app's UID: process separation, not container isolation. Imported code runs only after your explicit trust acknowledgement (runtime phases).")
            }
            InfoCard("App lock") {
                Text(
                    "PIN / biometric app lock arrives with the Phase 7 security " +
                        "hardening. Until then, protect this device with its own " +
                        "lock screen — MobileHost does not pretend otherwise."
                )
            }
            InfoCard("Audit trail") {
                if (events.isEmpty()) {
                    Text(
                        "No audited actions yet. Project creation, deletion, " +
                            "gateway changes and restores are recorded here.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    events.forEach { event ->
                        Text(
                            "${format.format(Date(event.timestampMillis))} · " +
                                "${event.action} · ${event.targetId ?: ""} · ${event.result}",
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontFamily = com.mobilehost.app.ui.theme.Mono
                            )
                        )
                        Spacer(Modifier.height(Dimens.Space4))
                    }
                }
            }
        }
    }
}
