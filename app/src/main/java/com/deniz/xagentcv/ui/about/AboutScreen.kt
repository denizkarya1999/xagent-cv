package com.deniz.xagentcv.ui.about

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.deniz.xagentcv.AppInfo
import com.deniz.xagentcv.ui.FieldLabel
import com.deniz.xagentcv.ui.SectionCard
import com.deniz.xagentcv.ui.theme.AppIcons
import com.deniz.xagentcv.ui.theme.Spacing

/** Version name as installed, read from PackageManager (not hard-coded). */
private fun installedVersion(context: Context): String = try {
    val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        context.packageManager.getPackageInfo(context.packageName, android.content.pm.PackageManager.PackageInfoFlags.of(0))
    } else {
        context.packageManager.getPackageInfo(context.packageName, 0)
    }
    info.versionName ?: "unknown"
} catch (e: Exception) {
    "unknown"
}

private fun openWebsite(context: Context) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, AppInfo.WEBSITE_URL.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: ActivityNotFoundException) {
        // No browser installed: nothing to open.
    }
}

@Composable
fun AboutScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val version = remember { installedVersion(context) }
    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Spacing.screen),
        verticalArrangement = Arrangement.spacedBy(Spacing.section),
    ) {
        SectionCard {
            Text(AppInfo.NAME, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Text(AppInfo.DESCRIPTION, style = MaterialTheme.typography.bodyLarge)
        }
        SectionCard {
            InfoRow("App name", AppInfo.NAME)
            HorizontalDivider()
            InfoRow("Version", version)
            HorizontalDivider()
            InfoRow("Release date", AppInfo.RELEASE_DATE)
            HorizontalDivider()
            InfoRow("Developer", AppInfo.DEVELOPER)
            HorizontalDivider()
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clickable(role = Role.Button, onClickLabel = "Open website") { openWebsite(context) },
                verticalArrangement = Arrangement.Center,
            ) {
                FieldLabel("Website")
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.small)) {
                    Text(
                        AppInfo.WEBSITE_URL,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.primary,
                        textDecoration = TextDecoration.Underline,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Icon(AppIcons.OpenLink, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                }
            }
        }
        SectionCard {
            InfoRow("Models", AppInfo.MODELS)
            HorizontalDivider()
            Text(AppInfo.OPTIMIZED_FOR, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            Text(AppInfo.DISCLAIMER, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.tiny)) {
        FieldLabel(label)
        Text(value, style = MaterialTheme.typography.bodyLarge)
    }
}
