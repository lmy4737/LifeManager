package com.lifemanager.app.ui.fitness

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.lifemanager.app.data.fitness.Exercise
import com.lifemanager.app.data.fitness.FitnessRepository
import com.lifemanager.app.data.fitness.Plan

/** FitnessScreen 内部页面状态（全部在页内用 rememberSaveable 切换，不新增路由、不自造转场动画） */
private const val PAGE_HOME = 0
private const val PAGE_PLAN_DETAIL = 1
private const val PAGE_PICKER = 2
private const val PAGE_LIBRARY = 3
private const val PAGE_EXERCISE_EDIT = 4

/**
 * 健身模块入口，签名与路由由母会话的 LifeManagerApp 接通（保持 `onBack, modifier` 不变）。
 *
 * 页面层级（每一层都用 SubPageScaffold 包整页，返回箭头由脚手架统一提供）：
 * - 健身首页 = 计划列表 → 计划详情 → 动作选择器；健身首页 → 动作库 → 添加 / 编辑动作
 * - 首页返回 → 母界面；计划详情返回 → 计划列表；选择器返回 → 计划详情当天；
 *   动作库返回 → 健身首页；添加 / 编辑动作返回 → 动作库
 *
 * 数据流：动作列表、计划列表、各计划动作条目数都在这里一次收集，子页面直接拿现成列表；
 * 计划某天的条目由对应页面按 (planId, dayIndex) 订阅仓库的 setsFor 流。
 */
@Composable
fun FitnessScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val repository = remember(context) { FitnessRepository.shared(context) }

    var exercises by remember { mutableStateOf(emptyList<Exercise>()) }
    var exercisesLoaded by remember { mutableStateOf(false) }
    var plans by remember { mutableStateOf(emptyList<Plan>()) }
    var plansLoaded by remember { mutableStateOf(false) }
    var entryCounts by remember { mutableStateOf(emptyMap<Long, Int>()) }

    LaunchedEffect(repository) {
        repository.exercises.collect { list ->
            exercises = list
            exercisesLoaded = true
        }
    }
    LaunchedEffect(repository) {
        repository.plans.collect { list ->
            plans = list
            plansLoaded = true
        }
    }
    LaunchedEffect(repository) {
        repository.planEntryCounts.collect { counts -> entryCounts = counts }
    }

    var page by rememberSaveable { mutableStateOf(PAGE_HOME) }
    var activePlanId by rememberSaveable { mutableStateOf(NO_ID) }
    var activeDay by rememberSaveable { mutableStateOf(1) }
    var activeExerciseId by rememberSaveable { mutableStateOf(NO_ID) }

    when (page) {
        PAGE_PLAN_DETAIL, PAGE_PICKER -> {
            val plan = plans.firstOrNull { it.id == activePlanId }
            if (plan == null) {
                if (plansLoaded) {
                    LaunchedEffect(Unit) { page = PAGE_HOME }
                }
            } else {
                val day = activeDay.coerceIn(1, plan.cycleDays)
                if (page == PAGE_PICKER) {
                    ExercisePickerPage(
                        repository = repository,
                        plan = plan,
                        dayIndex = day,
                        exercises = exercises,
                        onBack = { page = PAGE_PLAN_DETAIL },
                        onPicked = { page = PAGE_PLAN_DETAIL },
                        modifier = modifier,
                    )
                } else {
                    PlanDetailPage(
                        repository = repository,
                        plan = plan,
                        exercises = exercises,
                        dayIndex = day,
                        onSelectDay = { activeDay = it },
                        onBack = { page = PAGE_HOME },
                        onAddExercise = { page = PAGE_PICKER },
                        modifier = modifier,
                    )
                }
            }
        }

        PAGE_LIBRARY -> ExerciseLibraryPage(
            repository = repository,
            exercises = exercises,
            loaded = exercisesLoaded,
            onBack = { page = PAGE_HOME },
            onAddExercise = {
                activeExerciseId = NO_ID
                page = PAGE_EXERCISE_EDIT
            },
            onEditExercise = { id ->
                activeExerciseId = id
                page = PAGE_EXERCISE_EDIT
            },
            modifier = modifier,
        )

        PAGE_EXERCISE_EDIT -> {
            if (activeExerciseId == NO_ID) {
                ExerciseEditPage(
                    repository = repository,
                    exercise = null,
                    takenNameKeys = remember(exercises) { takenExerciseNameKeys(exercises, NO_ID) },
                    onBack = { page = PAGE_LIBRARY },
                    onSaved = { page = PAGE_LIBRARY },
                    modifier = modifier,
                )
            } else {
                val editing = exercises.firstOrNull { it.id == activeExerciseId }
                when {
                    editing != null -> ExerciseEditPage(
                        repository = repository,
                        exercise = editing,
                        takenNameKeys = remember(exercises, editing.id) {
                            takenExerciseNameKeys(exercises, editing.id)
                        },
                        onBack = { page = PAGE_LIBRARY },
                        onSaved = { page = PAGE_LIBRARY },
                        modifier = modifier,
                    )
                    exercisesLoaded -> LaunchedEffect(Unit) { page = PAGE_LIBRARY }
                    else -> Unit
                }
            }
        }

        else -> FitnessHomePage(
            repository = repository,
            plans = plans,
            entryCounts = entryCounts,
            loaded = plansLoaded,
            onBack = onBack,
            onOpenPlan = { planId ->
                activePlanId = planId
                activeDay = 1
                page = PAGE_PLAN_DETAIL
            },
            onOpenLibrary = { page = PAGE_LIBRARY },
            modifier = modifier,
        )
    }
}