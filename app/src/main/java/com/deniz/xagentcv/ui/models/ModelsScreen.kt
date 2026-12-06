package com.deniz.xagentcv.ui.models

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deniz.xagentcv.MainViewModel
import com.deniz.xagentcv.ml.ModelFiles
import com.deniz.xagentcv.ui.Banner
import com.deniz.xagentcv.ui.BannerKind
import com.deniz.xagentcv.ui.SectionCard
import com.deniz.xagentcv.ui.quietTrackColor
import com.deniz.xagentcv.ui.theme.AppIcons
import com.deniz.xagentcv.ui.theme.Spacing

/**
 * Shown instead of the Detect screen when the models are missing or cannot be loaded.
 * Says exactly which files are missing and where they belong, and offers "Import models".
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ModelsScreen(vm: MainViewModel, scan: ModelFiles.Scan, failure: String?, modifier: Modifier = Modifier) {
    val progress by vm.importProgress.collectAsStateWithLifecycle()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) vm.importModels(uris)
    }
    val context = LocalContext.current
    // The folder `adb push` can write to: the app's external files folder (the first one that is scanned).
    val adbFolder = scan.folders.firstOrNull()?.dir?.path
        ?: context.getExternalFilesDir(ModelFiles.DIR_NAME)?.path
        ?: "${context.filesDir.path}/${ModelFiles.DIR_NAME}"

    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Spacing.screen),
        verticalArrangement = Arrangement.spacedBy(Spacing.section),
    ) {
        Text(
            text = if (failure == null) "Models not found" else "Models could not be loaded",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.semantics { heading() },
        )
        if (failure != null) Banner(failure, BannerKind.ERROR)

        SectionCard(title = "What is needed") {
            Text(
                "xAgent CV needs four files. They are made by the notebook xAgent_CV_Model_Export.ipynb and saved in " +
                    "Machine Learning/Exports on Google Drive.",
                style = MaterialTheme.typography.bodyLarge,
            )
            for (folder in scan.folders) {
                SelectionContainer {
                    Text(folder.dir.path, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                }
                for (name in ModelFiles.REQUIRED) {
                    val present = name in folder.present
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.small)) {
                        Icon(
                            imageVector = if (present) AppIcons.Check else AppIcons.Close,
                            contentDescription = null,
                            tint = if (present) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = if (present) "$name: found" else "$name: missing",
                            style = MaterialTheme.typography.bodyLarge,
                            color = if (present) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
        }

        SectionCard(title = "Option 1: import from this phone") {
            Text(
                "Download the four files to the phone (for example with the Google Drive app), then tap Import models " +
                    "and select them. You can select several files at once.",
                style = MaterialTheme.typography.bodyLarge,
            )
            if (progress.running) {
                Text(
                    "Copying ${progress.currentFile ?: ""}: ${progress.copiedBytes / MB} of ${progress.totalBytes / MB} MB",
                    style = MaterialTheme.typography.bodyMedium,
                )
                LinearProgressIndicator(progress = { progress.fraction }, modifier = Modifier.fillMaxWidth(), trackColor = quietTrackColor())
            }
            progress.message?.let { Banner(it, if (progress.failed) BannerKind.ERROR else BannerKind.INFO) }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.small)) {
                Button(onClick = { picker.launch(arrayOf("*/*")) }, enabled = !progress.running) {
                    Icon(AppIcons.Import, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(Spacing.small))
                    Text("Import models")
                }
                OutlinedButton(onClick = vm::loadModels, enabled = !progress.running) {
                    Icon(AppIcons.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(Spacing.small))
                    Text("Check again")
                }
            }
        }

        SectionCard(title = "Option 2: copy from a computer") {
            Text("With the phone connected by USB, run this for each of the four files, then tap Check again:", style = MaterialTheme.typography.bodyLarge)
            SelectionContainer {
                Text(
                    text = ModelFiles.REQUIRED.joinToString("\n") { "adb push $it $adbFolder/" },
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                )
            }
        }
    }
}

private const val MB = 1024L * 1024L
