package com.deniz.xagentcv.ui.prompt

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deniz.xagentcv.MainViewModel
import com.deniz.xagentcv.PromptTestState
import com.deniz.xagentcv.core.ActionRules
import com.deniz.xagentcv.core.PromptBudget
import com.deniz.xagentcv.core.PromptBuilder
import com.deniz.xagentcv.core.PromptConfig
import com.deniz.xagentcv.core.PromptDraft
import com.deniz.xagentcv.core.ReasoningMode
import com.deniz.xagentcv.core.RobotAction
import com.deniz.xagentcv.data.AppSettings
import com.deniz.xagentcv.ml.ActionSource
import com.deniz.xagentcv.ml.ModelState
import com.deniz.xagentcv.ui.Banner
import com.deniz.xagentcv.ui.BannerKind
import com.deniz.xagentcv.ui.FieldLabel
import com.deniz.xagentcv.ui.SectionCard
import com.deniz.xagentcv.ui.quietSliderColors
import com.deniz.xagentcv.ui.quietTrackColor
import com.deniz.xagentcv.ui.theme.AppIcons
import com.deniz.xagentcv.ui.theme.Spacing
import com.deniz.xagentcv.ui.theme.XAgentTheme
import kotlin.math.roundToInt

private const val EXAMPLE_SCENE = "person (92%) left, near"

/**
 * "Prompt and Actions": the instruction, the reasoning mode, the answer length, the action list and
 * the reflex / fallback actions, with a live preview of the final prompt and its token budget.
 * Edits are kept as a draft until "Save"; everything saved survives restarts.
 */
@Composable
fun PromptScreen(vm: MainViewModel, modifier: Modifier = Modifier) {
    val draft by vm.draft.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val models by vm.models.collectAsStateWithLifecycle()
    val test by vm.promptTest.collectAsStateWithLifecycle()

    val errors = draft.errors()
    val config = draft.toConfig()
    // `models` is a key so the count switches from an estimate to exact once the tokenizer is loaded.
    val budget = remember(config, models is ModelState.Ready) { vm.budgetReport(config) }
    val dirty = !draft.isSameAs(settings.prompt)
    val canSave = dirty && errors.isEmpty() && budget.level != PromptBudget.Level.BLOCK
    var saveMessage by remember { mutableStateOf<String?>(null) }
    var saveFailed by remember { mutableStateOf(false) }
    var confirmReset by rememberSaveable { mutableStateOf(false) }

    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Spacing.screen),
        verticalArrangement = Arrangement.spacedBy(Spacing.section),
    ) {
        InstructionCard(draft, errors, vm)
        AnswerCard(draft, errors, vm)
        ActionsCard(draft, errors, vm)
        SpecialActionsCard(draft, errors, vm)
        PreviewCard(config, budget)

        SectionCard {
            if (dirty) {
                Text("You have changes that are not saved.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            saveMessage?.let { Banner(it, if (saveFailed) BannerKind.ERROR else BannerKind.INFO) }
            SaveButtons(
                canSave = canSave,
                dirty = dirty,
                onSave = {
                    val problem = vm.saveDraft()
                    saveFailed = problem != null
                    saveMessage = problem ?: "Saved."
                },
                onDiscard = {
                    vm.discardDraft()
                    saveMessage = null
                },
                onReset = { confirmReset = true },
            )
        }

        TestCard(test, onTest = vm::testDraft)
        AppSettingsCard(settings, vm)
    }

    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text("Reset to defaults?") },
            text = { Text("The instruction, the action list and every setting on this screen go back to their defaults.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        vm.resetToDefaults()
                        confirmReset = false
                        saveFailed = false
                        saveMessage = "Everything was reset to the defaults."
                    },
                ) { Text("Reset") }
            },
            dismissButton = { TextButton(onClick = { confirmReset = false }) { Text("Cancel") } },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SaveButtons(canSave: Boolean, dirty: Boolean, onSave: () -> Unit, onDiscard: () -> Unit, onReset: () -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.small)) {
        Button(onClick = onSave, enabled = canSave) { Text("Save") }
        OutlinedButton(onClick = onDiscard, enabled = dirty) { Text("Discard changes") }
        TextButton(onClick = onReset) { Text("Reset to defaults") }
    }
}

@Composable
private fun InstructionCard(draft: PromptDraft, errors: Map<String, String>, vm: MainViewModel) {
    val error = errors[PromptBuilder.FIELD_INSTRUCTION]
    SectionCard(title = "Instruction") {
        OutlinedTextField(
            value = draft.instruction,
            onValueChange = { text -> vm.updateDraft { it.copy(instruction = text) } },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("What the model is told") },
            isError = error != null,
            supportingText = { Text(error ?: "${draft.instruction.length} of ${PromptConfig.MAX_INSTRUCTION_LENGTH} characters") },
            minLines = 2,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AnswerCard(draft: PromptDraft, errors: Map<String, String>, vm: MainViewModel) {
    val tokenError = errors[PromptBuilder.FIELD_MAX_TOKENS]
    SectionCard(title = "Answer") {
        FieldLabel("Reasoning")
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            ReasoningMode.entries.forEachIndexed { index, mode ->
                SegmentedButton(
                    selected = draft.reasoning == mode,
                    onClick = { vm.updateDraft { it.copy(reasoning = mode) } },
                    shape = SegmentedButtonDefaults.itemShape(index = index, count = ReasoningMode.entries.size),
                ) { Text(mode.label) }
            }
        }
        Text(
            text = when (draft.reasoning) {
                ReasoningMode.OFF -> "Off: the model answers with the action name only. Fastest."
                ReasoningMode.SHORT -> "Short: the model gives the action name, then one short reason."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedTextField(
            value = draft.maxTokensText,
            onValueChange = { text -> vm.updateDraft { it.copy(maxTokensText = text.filter(Char::isDigit).take(4)) } },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Max answer tokens") },
            isError = tokenError != null,
            supportingText = { Text(tokenError ?: "How long the answer may be. Default ${PromptConfig.DEFAULT_MAX_ANSWER_TOKENS}.") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        )
    }
}

@Composable
private fun ActionsCard(draft: PromptDraft, errors: Map<String, String>, vm: MainViewModel) {
    // null = no dialog, -1 = add, otherwise the index being edited.
    var editing by rememberSaveable { mutableStateOf<Int?>(null) }

    SectionCard(title = "Actions") {
        Text(
            "The model must answer with one of these names. Names are UPPER_SNAKE_CASE and unique. " +
                "The description is optional and is shown to the model.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        errors[PromptBuilder.FIELD_ACTIONS]?.let { Banner(it, BannerKind.ERROR) }
        for (notice in draft.notices) {
            Banner(notice, BannerKind.WARNING)
        }
        if (draft.notices.isNotEmpty()) {
            TextButton(onClick = { vm.updateDraft { it.withoutNotices() } }) { Text("Dismiss") }
        }

        draft.actions.forEachIndexed { index, action ->
            if (index > 0) HorizontalDivider()
            ActionRow(
                action = action,
                role = buildList {
                    if (action.name == draft.reflexAction) add("reflex")
                    if (action.name == draft.fallbackAction) add("fallback")
                }.joinToString(", "),
                canMoveUp = index > 0,
                canMoveDown = index < draft.actions.lastIndex,
                canDelete = draft.actions.size > 1,
                onUp = { vm.updateDraft { it.moveAction(index, -1) } },
                onDown = { vm.updateDraft { it.moveAction(index, 1) } },
                onEdit = { editing = index },
                onDelete = { vm.updateDraft { it.deleteAction(index) } },
            )
        }
        OutlinedButton(onClick = { editing = -1 }) {
            Icon(AppIcons.Add, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(Spacing.small))
            Text("Add action")
        }
    }

    editing?.let { index ->
        val existing = draft.actions.getOrNull(index)
        ActionDialog(
            existing = existing,
            otherNames = draft.actions.filterIndexed { i, _ -> i != index }.map { it.name },
            onDismiss = { editing = null },
            onConfirm = { name, description ->
                vm.updateDraft { current ->
                    (if (existing == null) current.addAction(name, description) else current.editAction(index, name, description)) ?: current
                }
                editing = null
            },
        )
    }
}

@Composable
private fun ActionRow(
    action: RobotAction,
    role: String,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    canDelete: Boolean,
    onUp: () -> Unit,
    onDown: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Text(action.name, style = MaterialTheme.typography.titleMedium, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold)
        if (action.description.isNotBlank()) {
            Text(action.description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (role.isNotEmpty()) {
            Text("Used as: $role", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onUp, enabled = canMoveUp) { Icon(AppIcons.Up, contentDescription = "Move ${action.name} up") }
            IconButton(onClick = onDown, enabled = canMoveDown) { Icon(AppIcons.Down, contentDescription = "Move ${action.name} down") }
            Spacer(Modifier.weight(1f))
            IconButton(onClick = onEdit) { Icon(AppIcons.Edit, contentDescription = "Edit ${action.name}") }
            IconButton(onClick = onDelete, enabled = canDelete) { Icon(AppIcons.Delete, contentDescription = "Delete ${action.name}") }
        }
    }
}

@Composable
private fun ActionDialog(
    existing: RobotAction?,
    otherNames: List<String>,
    onDismiss: () -> Unit,
    onConfirm: (String, String) -> Unit,
) {
    var name by rememberSaveable { mutableStateOf(existing?.name ?: "") }
    var description by rememberSaveable { mutableStateOf(existing?.description ?: "") }
    var touched by rememberSaveable { mutableStateOf(existing != null) }
    val nameError = ActionRules.nameError(name, otherNames)
    val descriptionError = ActionRules.descriptionError(description)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "Add action" else "Edit action") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.small)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = {
                        name = ActionRules.normalizeName(it).take(ActionRules.MAX_NAME_LENGTH + 1)
                        touched = true
                    },
                    label = { Text("Name") },
                    isError = touched && nameError != null,
                    supportingText = { Text(if (touched && nameError != null) nameError else "For example TURN_LEFT") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it.replace('\n', ' ') },
                    label = { Text("Description (optional)") },
                    isError = descriptionError != null,
                    supportingText = { Text(descriptionError ?: "${description.length} of ${ActionRules.MAX_DESCRIPTION_LENGTH} characters, one line") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(name, description) },
                enabled = nameError == null && descriptionError == null,
            ) { Text(if (existing == null) "Add" else "Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun SpecialActionsCard(draft: PromptDraft, errors: Map<String, String>, vm: MainViewModel) {
    val names = draft.actions.map { it.name }
    SectionCard(title = "Reflex and fallback") {
        ActionPicker(
            label = "Reflex action",
            help = "Used at once, without the VLM, when one object fills more of the frame than the reflex limit on two frames in a row.",
            value = draft.reflexAction,
            options = names,
            error = errors[PromptBuilder.FIELD_REFLEX],
            onPick = { name -> vm.updateDraft { it.copy(reflexAction = name) } },
        )
        HorizontalDivider()
        ActionPicker(
            label = "Fallback action",
            help = "Used when the model's answer is empty or names no allowed action.",
            value = draft.fallbackAction,
            options = names,
            error = errors[PromptBuilder.FIELD_FALLBACK],
            onPick = { name -> vm.updateDraft { it.copy(fallbackAction = name) } },
        )
    }
}

@Composable
private fun ActionPicker(label: String, help: String, value: String, options: List<String>, error: String?, onPick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.tiny)) {
        FieldLabel(label)
        Box {
            OutlinedButton(onClick = { open = true }, modifier = Modifier.semantics { role = Role.DropdownList }) {
                Text(value, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.width(Spacing.small))
                Icon(AppIcons.Down, contentDescription = null, modifier = Modifier.size(18.dp))
            }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                for (option in options) {
                    DropdownMenuItem(
                        text = { Text(option, fontFamily = FontFamily.Monospace) },
                        onClick = {
                            onPick(option)
                            open = false
                        },
                    )
                }
            }
        }
        Text(
            text = error ?: help,
            style = MaterialTheme.typography.bodySmall,
            color = if (error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun PreviewCard(config: PromptConfig, budget: PromptBudget.Report) {
    SectionCard(title = "Final prompt") {
        Text(
            "This text is sent to the model together with the image. The detector line changes with every frame; " +
                "an example is shown here.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = PromptBuilder.build(config, EXAMPLE_SCENE),
            style = MaterialTheme.typography.bodyMedium,
            fontFamily = FontFamily.Monospace,
        )
        HorizontalDivider()
        LinearProgressIndicator(
            progress = { (budget.totalTokens.toFloat() / PromptBudget.CONTEXT_TOKENS).coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth(),
            trackColor = quietTrackColor(),
            color = when (budget.level) {
                PromptBudget.Level.OK -> MaterialTheme.colorScheme.primary
                PromptBudget.Level.WARN -> XAgentTheme.colors.warningText
                PromptBudget.Level.BLOCK -> MaterialTheme.colorScheme.error
            },
        )
        when (budget.level) {
            PromptBudget.Level.OK -> Text(budget.message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            PromptBudget.Level.WARN -> Banner(budget.message, BannerKind.WARNING)
            PromptBudget.Level.BLOCK -> Banner(budget.message + " Saving is blocked until it fits.", BannerKind.ERROR)
        }
        if (!budget.exact) {
            Text(
                "Token counts are estimates until the models are loaded.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun TestCard(test: PromptTestState, onTest: () -> Unit) {
    SectionCard(title = "Test") {
        Text(
            "Runs the prompt above (saved or not) on the latest camera frame or the opened file. Nothing is sent to the robot.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Button(onClick = onTest, enabled = !test.running) {
            Icon(AppIcons.Play, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(Spacing.small))
            Text("Test on current image")
        }
        if (test.running) LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), trackColor = quietTrackColor())
        test.message?.let { Banner(it, if (test.isError) BannerKind.ERROR else BannerKind.INFO) }
        if (test.running || test.action != null || test.answer.isNotEmpty() || test.sceneText.isNotEmpty()) {
            test.imageSource?.let {
                Text("Image: $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            FieldLabel("Detector")
            Text(test.sceneText.ifEmpty { "Running" }, style = MaterialTheme.typography.bodyLarge)
            FieldLabel("VLM answer")
            Text(test.answer.trimStart().ifBlank { if (test.running) "Thinking" else "(empty)" }, style = MaterialTheme.typography.bodyLarge)
            if (test.action != null) {
                FieldLabel("Parsed action")
                val source = when (test.source) {
                    ActionSource.VLM -> "from the answer"
                    ActionSource.FALLBACK -> "fallback"
                    ActionSource.REFLEX -> "reflex"
                    null -> ""
                }
                Text(
                    "Would run: ${test.action} ($source)" + (test.vlmTotalMs?.let { ", $it ms" } ?: ""),
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AppSettingsCard(settings: AppSettings, vm: MainViewModel) {
    SectionCard(title = "Settings") {
        val reflexLimit = remember(settings.reflexThresholdPercent) {
            // SliderState(start value, steps between the ends, range): one step every 5%.
            SliderState(
                settings.reflexThresholdPercent.toFloat(),
                (AppSettings.MAX_REFLEX_PERCENT - AppSettings.MIN_REFLEX_PERCENT) / 5 - 1,
                AppSettings.MIN_REFLEX_PERCENT.toFloat()..AppSettings.MAX_REFLEX_PERCENT.toFloat(),
            )
        }
        FieldLabel("Reflex limit: ${reflexLimit.value.roundToInt()}% of the frame")
        Slider(
            state = reflexLimit,
            colors = quietSliderColors(),
            onValueChange = { reflexLimit.value = (it / 5f).roundToInt() * 5f },
            onValueChangeFinished = { vm.updateSettings { it.copy(reflexThresholdPercent = reflexLimit.value.roundToInt()) } },
        )
        Text(
            "When one detected object covers more than this, the reflex action is used. Default 25%.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        HorizontalDivider()
        SwitchRow(
            title = "Send actions to robot from file mode",
            help = "Off: File mode only shows \"Would run: ACTION\".",
            checked = settings.sendFileActionsToRobot,
            onChange = { on -> vm.updateSettings { it.copy(sendFileActionsToRobot = on) } },
        )
        HorizontalDivider()
        SwitchRow(
            title = "Show debug line",
            help = "Shows YOLO speed, VLM latency and memory use under the result.",
            checked = settings.showDebugLine,
            onChange = { on -> vm.updateSettings { it.copy(showDebugLine = on) } },
        )
        HorizontalDivider()
        ThreadPicker("YOLO threads", settings.yoloThreads) { n -> vm.updateSettings { it.copy(yoloThreads = n) } }
        ThreadPicker("VLM threads (reloads the model)", settings.vlmThreads) { n -> vm.updateSettings { it.copy(vlmThreads = n) } }
        Text(
            "CPU threads used by each model. More is not always faster: measure on your phone and keep the fastest.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun SwitchRow(title: String, help: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.item)) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(help, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ThreadPicker(label: String, value: Int, onPick: (Int) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.tiny)) {
        FieldLabel(label)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            AppSettings.THREAD_CHOICES.forEachIndexed { index, threads ->
                SegmentedButton(
                    selected = value == threads,
                    onClick = { onPick(threads) },
                    shape = SegmentedButtonDefaults.itemShape(index = index, count = AppSettings.THREAD_CHOICES.size),
                ) { Text(threads.toString()) }
            }
        }
    }
}
