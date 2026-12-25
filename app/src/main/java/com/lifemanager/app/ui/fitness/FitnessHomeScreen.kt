package com.lifemanager.app.ui.fitness

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import com.lifemanager.app.data.fitness.FitnessRepository
import com.lifemanager.app.data.fitness.Plan
import com.lifemanager.app.ui.components.AppButton
import com.lifemanager.app.ui.components.EmptyState
import com.lifemanager.app.ui.components.Footnote
import com.lifemanager.app.ui.components.PageContainer
import com.lifemanager.app.ui.components.PageHeader
import com.lifemanager.app.ui.components.SectionCard
import com.lifemanager.app.ui.components.SubPageScaffold
import com.lifemanager.app.ui.theme.Dimens
import kotlinx.coroutines.launch

/**
 * 健身首页 = 计划列表（最外层 SubPageScaffold + PageContainer + PageHeader）。
 * 列出所有计划卡片（计划名 + 循环 X 天 · Y 个动作），点卡片进入计划详情；
 * 每张卡片可「编辑计划 / 删除计划」；页面提供「＋ 新建计划」和「动作库」入口。
 * 新建 / 编辑计划、删除确认都是模块内液态玻璃弹窗，不新增路由。
 */
@Composable
internal fun FitnessHomePage(
    repository: FitnessRepository,
    plans: List<Plan>,
    entryCounts: Map<Long, Int>,
    loaded: Boolean,
    onBack: () -> Unit,
    onOpenPlan: (Long) -> Unit,
    onOpenLibrary: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    var showPlanDialog by rememberSaveable { mutableStateOf(false) }
    var planDialogId by rememberSaveable { mutableStateOf(NO_ID) }
    var deletePlanId by rememberSaveable { mutableStateOf(NO_ID) }

    SubPageScaffold(title = "健身", onBack = onBack, modifier = modifier) { inner ->
        PageContainer(modifier = Modifier.padding(inner)) {
            PageHeader(
                title = "健身",
                subtitle = "把动作编成循环计划，每天练什么一目了然。",
            )

            AppButton(
                text = "＋ 新建计划",
                onClick = {
                    planDialogId = NO_ID
                    showPlanDialog = true
                },
            )
            AppButton(text = "动作库", onClick = onOpenLibrary)

            when {
                !loaded -> Unit
                plans.isEmpty() -> EmptyState(
                    icon = Icons.Filled.Favorite,
                    title = "还没有训练计划",
                    hint = "点上面的「＋ 新建计划」，比如建一个循环 3 天的「三分化」。",
                )
                else -> {
                    plans.forEach { plan ->
                        key(plan.id) {
                            PlanCard(
                                plan = plan,
                                entryCount = entryCounts[plan.id] ?: 0,
                                onOpen = { onOpenPlan(plan.id) },
                                onEdit = {
                                    planDialogId = plan.id
                                    showPlanDialog = true
                                },
                                onDelete = { deletePlanId = plan.id },
                            )
                        }
                    }
                    Footnote("点计划卡片进入每天的安排；一个动作可以安排在不同天，同一个动作同一天只能放一次。")
                }
            }
        }
    }

    if (showPlanDialog) {
        val editingPlan = plans.firstOrNull { it.id == planDialogId }
        if (planDialogId == NO_ID || editingPlan != null) {
            PlanEditDialog(
                repository = repository,
                plan = editingPlan,
                onDismiss = { showPlanDialog = false },
                onSaved = { showPlanDialog = false },
            )
        }
    }

    val deletingPlan = plans.firstOrNull { it.id == deletePlanId }
    if (deletingPlan != null) {
        FitnessGlassDialog(onDismissRequest = { deletePlanId = NO_ID }) {
            Text(text = "删除计划", style = MaterialTheme.typography.titleLarge)
            Text(
                text = "确定删除计划「${deletingPlan.name}」吗？计划里各天的动作安排会一并删除，动作库里的动作不受影响。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FitnessGlassDialogActions(
                confirmText = "删除",
                confirmEnabled = true,
                onDismiss = { deletePlanId = NO_ID },
                onConfirm = {
                    val target = deletingPlan
                    deletePlanId = NO_ID
                    scope.launch { repository.deletePlan(target.id) }
                },
            )
        }
    }
}

/** 一张计划卡片：计划名 + 「循环 X 天 · Y 个动作」+ 编辑计划 / 删除计划入口 */
@Composable
private fun PlanCard(
    plan: Plan,
    entryCount: Int,
    onOpen: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    SectionCard {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onOpen)
                .padding(vertical = Dimens.gapXs),
            verticalArrangement = Arrangement.spacedBy(Dimens.gapXs),
        ) {
            Text(
                text = plan.name,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "循环 ${plan.cycleDays} 天 · $entryCount 个动作",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Dimens.gapSm),
        ) {
            SmallGlassButton(text = "编辑计划", onClick = onEdit)
            SmallGlassButton(
                text = "删除计划",
                onClick = onDelete,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * 新建 / 编辑计划弹窗（液态玻璃）：计划名必填 + 循环天数步进器（1..14，默认 3 天）。
 * 编辑时如果把循环天数改小，而将被裁掉的天里有动作安排，先弹确认说明会一并移除。
 */
@Composable
private fun PlanEditDialog(
    repository: FitnessRepository,
    plan: Plan?,
    onDismiss: () -> Unit,
    onSaved: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var name by rememberSaveable(plan?.id) { mutableStateOf(plan?.name ?: "") }
    var cycleDays by rememberSaveable(plan?.id) {
        mutableStateOf(plan?.cycleDays ?: FitnessRepository.DEFAULT_CYCLE_DAYS)
    }
    var busy by remember { mutableStateOf(false) }
    var trimWarning by remember { mutableStateOf(0) }
    val trimmedName = name.trim()
    val isEdit = plan != null

    fun performUpdate(target: Plan) {
        if (busy) return
        busy = true
        scope.launch {
            val result = runCatching { repository.updatePlan(target.id, trimmedName, cycleDays) }
            busy = false
            result.fold(
                onSuccess = { onSaved() },
                onFailure = { failure ->
                    Toast.makeText(context, failure.message ?: "保存失败，请重试", Toast.LENGTH_SHORT).show()
                },
            )
        }
    }

    fun submit() {
        if (busy || trimmedName.isEmpty()) return
        val target = plan
        if (target == null) {
            busy = true
            scope.launch {
                val result = runCatching { repository.addPlan(trimmedName, cycleDays) }
                busy = false
                result.fold(
                    onSuccess = { onSaved() },
                    onFailure = { failure ->
                        Toast.makeText(context, failure.message ?: "保存失败，请重试", Toast.LENGTH_SHORT).show()
                    },
                )
            }
        } else {
            busy = true
            scope.launch {
                val removed = runCatching { repository.countEntriesBeyond(target.id, cycleDays) }.getOrDefault(0)
                busy = false
                if (removed > 0) trimWarning = removed else performUpdate(target)
            }
        }
    }

    val warningCount = trimWarning
    if (warningCount > 0 && plan != null) {
        val droppedFrom = cycleDays + 1
        val rangeText = if (droppedFrom == plan.cycleDays) {
            "第 ${plan.cycleDays} 天"
        } else {
            "第 $droppedFrom–${plan.cycleDays} 天"
        }
        FitnessGlassDialog(onDismissRequest = { if (!busy) trimWarning = 0 }) {
            Text(text = "减少循环天数", style = MaterialTheme.typography.titleLarge)
            Text(
                text = "改成循环 $cycleDays 天后，$rangeText 里的 $warningCount 个动作安排会被一并移除，无法恢复。动作库里的动作不受影响。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FitnessGlassDialogActions(
                confirmText = "移除并保存",
                confirmEnabled = !busy,
                onDismiss = { if (!busy) trimWarning = 0 },
                onConfirm = { performUpdate(plan) },
            )
        }
        return
    }

    FitnessGlassDialog(onDismissRequest = { if (!busy) onDismiss() }) {
        Text(
            text = if (isEdit) "编辑计划" else "新建计划",
            style = MaterialTheme.typography.titleLarge,
        )
        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge,
            label = { Text("计划名称（必填）") },
            placeholder = { Text("例如：三分化", style = MaterialTheme.typography.bodyLarge) },
            colors = fitnessFieldColors(),
        )
        Text(
            text = "循环天数（1–14 天）",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        CycleDaysStepper(days = cycleDays, onDaysChange = { cycleDays = it })
        FitnessGlassDialogActions(
            confirmText = "保存",
            confirmEnabled = trimmedName.isNotEmpty() && !busy,
            onDismiss = { if (!busy) onDismiss() },
            onConfirm = { submit() },
        )
    }
}