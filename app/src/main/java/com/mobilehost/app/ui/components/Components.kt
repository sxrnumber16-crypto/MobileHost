package com.mobilehost.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.mobilehost.app.ui.theme.Dimens
import com.mobilehost.app.ui.theme.MHColors
import com.mobilehost.app.ui.theme.Mono

/**
 * Shared UI kit (v1.1.0 design system). Every screen builds from
 * these pieces so spacing, radii, type and status colours stay
 * identical app-wide. Tokens live in ui.theme (MHColors / Dimens /
 * MobileHostTypography).
 */

// ---------------------------------------------------------------------
// App bar
// ---------------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScreenTopBar(title: String, onBack: (() -> Unit)? = null) {
    TopAppBar(
        title = { Text(title, style = MaterialTheme.typography.titleLarge) },
        navigationIcon = {
            if (onBack != null) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.background,
            titleContentColor = MaterialTheme.colorScheme.onBackground,
            navigationIconContentColor = MaterialTheme.colorScheme.onBackground
        )
    )
}

// ---------------------------------------------------------------------
// Cards & section headers
// ---------------------------------------------------------------------

/** The one card style: 16dp radius, 16dp padding, 1dp border, flat. */
@Composable
fun MHCard(
    modifier: Modifier = Modifier,
    title: String? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(Dimens.CardRadius),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(modifier = Modifier.padding(Dimens.CardPadding)) {
            if (title != null) {
                MHSectionHeader(title)
                Spacer(Modifier.height(Dimens.Space12))
            }
            content()
        }
    }
}

@Composable
fun MHSectionHeader(title: String, modifier: Modifier = Modifier) {
    Text(
        title,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = modifier
    )
}

/** Legacy name kept for existing screens; identical to [MHCard]. */
@Composable
fun InfoCard(
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    MHCard(modifier = modifier, title = title) { content() }
}

// ---------------------------------------------------------------------
// Rows
// ---------------------------------------------------------------------

/**
 * Label/value row. [monoValue] renders the value in monospace —
 * use it for URLs, IPs, ports, hashes and other technical values.
 */
@Composable
fun StatusRow(
    label: String,
    value: String,
    valueColor: Color? = null,
    monoValue: Boolean = false
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = Dimens.Space4),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        Spacer(Modifier.width(Dimens.Space16))
        Text(
            value,
            style = if (monoValue) {
                MaterialTheme.typography.bodyMedium.copy(fontFamily = Mono)
            } else {
                MaterialTheme.typography.bodyMedium
            },
            color = valueColor ?: MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.End
        )
    }
}

/** Full-width list row: leading icon, title, subtitle, trailing slot. */
@Composable
fun MHListRow(
    title: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    subtitle: String? = null,
    subtitleMono: Boolean = false,
    onClick: (() -> Unit)? = null,
    trailing: @Composable (() -> Unit)? = null
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier)
            .padding(horizontal = Dimens.ScreenPadding, vertical = Dimens.Space12),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) {
            Icon(
                icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(24.dp)
            )
            Spacer(Modifier.width(Dimens.Space16))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) {
                Text(
                    subtitle,
                    style = if (subtitleMono) {
                        MaterialTheme.typography.bodyMedium.copy(fontFamily = Mono)
                    } else {
                        MaterialTheme.typography.bodyMedium
                    },
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        if (trailing != null) {
            Spacer(Modifier.width(Dimens.Space8))
            trailing()
        }
    }
}

// ---------------------------------------------------------------------
// Status chip
// ---------------------------------------------------------------------

/** Semantic colour for a status label (single source of truth). */
fun statusColorFor(status: String): Color {
    val s = status.trim().uppercase()
    return when {
        s.startsWith("RUNNING") || s.startsWith("VERIFIED") ||
            s.startsWith("CONNECTED") -> MHColors.Success
        s.startsWith("ERROR") || s.contains("FAILED") || s.contains("FAILURE") -> MHColors.Error
        s.contains("STARTING") || s.contains("PENDING") || s.contains("CONNECTING") ||
            s.contains("RECONNECTING") || s.contains("DEGRADED") ||
            s.contains("NOT VERIFIED") || s.contains("UNVERIFIED") -> MHColors.Warning
        s == "STOPPED" || s == "DISCONNECTED" || s.contains("NOT INSTALLED") ||
            s.contains("NOT CONFIGURED") || s.contains("NOT CONNECTED") -> MHColors.TextMuted
        else -> MHColors.Primary
    }
}

/** Small pill with a status dot; colour comes from [statusColorFor]. */
@Composable
fun MHStatusChip(text: String, modifier: Modifier = Modifier) {
    val color = statusColorFor(text)
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(color.copy(alpha = 0.14f))
            .padding(horizontal = Dimens.Space12, vertical = Dimens.Space4 + 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(color)
        )
        Spacer(Modifier.width(Dimens.Space8 - 2.dp))
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            color = color
        )
    }
}

// ---------------------------------------------------------------------
// Buttons — 12dp radius, ≥48dp tall everywhere
// ---------------------------------------------------------------------

@Composable
fun MHPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(Dimens.ButtonRadius),
        modifier = modifier.heightIn(min = Dimens.MinTouchTarget)
    ) { Text(text) }
}

@Composable
fun MHSecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(Dimens.ButtonRadius),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = modifier.heightIn(min = Dimens.MinTouchTarget)
    ) { Text(text) }
}

@Composable
fun MHDangerButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(Dimens.ButtonRadius),
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.error,
            contentColor = MaterialTheme.colorScheme.onError
        ),
        modifier = modifier.heightIn(min = Dimens.MinTouchTarget)
    ) { Text(text) }
}

// ---------------------------------------------------------------------
// States
// ---------------------------------------------------------------------

@Composable
fun MHEmptyState(
    icon: ImageVector,
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = Dimens.Space24, vertical = Dimens.Space32),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(48.dp)
        )
        Spacer(Modifier.height(Dimens.Space16))
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(Dimens.Space8))
        Text(
            message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(Dimens.Space16))
            MHSecondaryButton(text = actionLabel, onClick = onAction)
        }
    }
}

/** Legacy text-only empty state, kept for existing call sites. */
@Composable
fun EmptyState(title: String, body: String) {
    Box(
        Modifier
            .fillMaxSize()
            .padding(Dimens.Space24),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                title,
                style = MaterialTheme.typography.titleLarge,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(Dimens.Space8))
            Text(
                body,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
fun LoadingState(message: String = "Loading…") {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator()
            Spacer(Modifier.height(Dimens.Space12))
            Text(message, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
fun ErrorState(message: String) {
    Box(
        Modifier
            .fillMaxSize()
            .padding(Dimens.Space24),
        contentAlignment = Alignment.Center
    ) {
        Text(
            message,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.error,
            textAlign = TextAlign.Center
        )
    }
}
