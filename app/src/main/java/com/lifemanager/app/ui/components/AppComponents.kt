package com.lifemanager.app.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.lifemanager.app.ui.theme.Dimens

/**
 * 页面基础组件集合。
 * 约定：分支页面只从这里和 ui/theme 取值，不自己写颜色/字号/间距。
 */

/**
 * 内容宽度容器：窗口宽度超过 [Dimens.contentMaxWidth]（平板 medium/expanded 档位）时限制最大宽度并水平居中，
 * 手机 compact 档位（窗口 < 600dp，远小于 720dp）保持原来的全宽布局不变。
 * 所有模块页面都通过它（或 PageContainer）自动获得平板限宽居中。
 */
@Composable
fun ContentWidthContainer(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
    ) {
        Box(
            modifier = Modifier
                .widthIn(max = Dimens.contentMaxWidth)
                .fillMaxWidth()
                .fillMaxHeight(),
            content = content,
        )
    }
}

/** 测试用语义标签（不是业务逻辑，仅用于 Robolectric 平板冒烟测试断言宽度与居中） */
object AppTestTags {
    const val PAGE_CONTENT = "page_content"
    const val SUBPAGE_TOP_BAR = "subpage_top_bar"
    const val HOME_BOTTOM_NAV = "home_bottom_nav"
    const val GLASS_DIALOG = "glass_dialog"
    const val APP_SPLASH = "app_splash"
    const val APP_SPLASH_TEXT = "app_splash_text"
}

/** 页面容器：可滚动 + 统一边距 + 统一间距。每个页面最外层内容区都用它。
 * 在平板等宽屏上内容列最大宽度限制为 [Dimens.contentMaxWidth] 并水平居中；手机上保持全宽。
 */
@Composable
fun PageContainer(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = Dimens.contentMaxWidth)
                .fillMaxWidth()
                .fillMaxHeight()
                .testTag(AppTestTags.PAGE_CONTENT)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Dimens.screenHorizontal, vertical = Dimens.screenVertical),
            verticalArrangement = Arrangement.spacedBy(Dimens.gapMd),
            content = content,
        )
    }
}

/**
 * 子界面脚手架：顶部一条液态玻璃胶囊栏（左上角简约返回箭头 + 标题，+ 系统返回键），
 * 没有底部导航栏。任何子页面（今日待办、健身、文档、记录、设置、教程页…）都必须用它包住整页。
 * 已经处理了状态栏/导航栏的安全区，content 拿到的 innerPadding 恒为 0，直接 `Modifier.padding(inner)` 即可。
 */
@Composable
fun SubPageScaffold(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable (PaddingValues) -> Unit,
) {
    BackHandler(onBack = onBack)
    Column(
        modifier = modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        // 顶部胶囊栏与内容列同宽居中：宽屏上限 contentMaxWidth（两侧同样留 screenHorizontal 边距）
        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.TopCenter,
        ) {
            Box(
                modifier = Modifier
                    .widthIn(max = Dimens.contentMaxWidth)
                    .fillMaxWidth()
                    .padding(horizontal = Dimens.screenHorizontal)
                    .padding(top = Dimens.gapSm, bottom = Dimens.gapXs),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(Dimens.topBarHeight)
                        .testTag(AppTestTags.SUBPAGE_TOP_BAR)
                        .clip(MaterialTheme.shapes.large)
                        .liquidGlass(MaterialTheme.shapes.large)
                        .padding(horizontal = Dimens.gapXs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "返回",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(Dimens.iconSize),
                        )
                    }
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                    )
                }
            }
        }
        Column(modifier = Modifier.fillMaxSize()) {
            content(PaddingValues(0.dp))
        }
    }
}

/** 页面大标题 + 一句说明（占位页、空页面都用它）。自定义背景下自动垫一块轻玻璃，保证任意壁纸上可读。 */
@Composable
fun PageHeader(title: String, subtitle: String? = null) {
    Column(
        modifier = Modifier.glassPlateIfCustomBackground(
            shape = MaterialTheme.shapes.large,
            horizontalPadding = Dimens.cardPadding,
            verticalPadding = Dimens.gapMd,
        ),
        verticalArrangement = Arrangement.spacedBy(Dimens.gapXs),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.primary,
        )
        if (!subtitle.isNullOrBlank()) {
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** 圆角液态玻璃卡片：一块带标题的内容区 */
@Composable
fun SectionCard(
    title: String? = null,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .liquidGlass(MaterialTheme.shapes.large)
            .padding(Dimens.cardPadding),
        verticalArrangement = Arrangement.spacedBy(Dimens.gapXs),
    ) {
        if (title != null) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
            Spacer(Modifier.height(Dimens.gapXs))
        }
        val columnScope = this
        // 卡片本身已是玻璃表面：内部脚注/空状态不再额外垫底板
        CompositionLocalProvider(LocalInsideGlassCard provides true) {
            columnScope.content()
        }
    }
}

/** 列表条目的文字行：「· 内容」 */
@Composable
fun BulletItem(text: String) {
    Text(
        text = "· $text",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onPrimaryContainer,
        modifier = Modifier.padding(vertical = 2.dp),
    )
}

/** 页脚小字 / 说明文字：自定义背景下若直接放在壁纸上会自动垫一块小玻璃；已在卡片里则只换成对比度更高的次级色 */
@Composable
fun Footnote(text: String) {
    val onCustomBackground = LocalCustomBackgroundLuma.current != null
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = if (onCustomBackground) {
            MaterialTheme.colorScheme.onSurfaceVariant
        } else {
            MaterialTheme.colorScheme.outline
        },
        modifier = Modifier.glassPlateIfCustomBackground(
            shape = MaterialTheme.shapes.medium,
            horizontalPadding = Dimens.gapMd,
            verticalPadding = Dimens.gapSm,
        ),
    )
}

/** 全宽主按钮：圆角液态玻璃胶囊 */
@Composable
fun AppButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .height(Dimens.buttonHeight)
            .frostedGlass(MaterialTheme.shapes.medium)
            .clickable(enabled = enabled, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary.copy(alpha = if (enabled) 1f else 0.4f),
        )
    }
}

/** 带开关的一行设置项：左边文字，右边开关（放在 SectionCard 里用） */
@Composable
fun ToggleRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = Dimens.gapXs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.weight(1f),
        )
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

/** 单选行：一排选项里只能选一个（如字体、主题） */
@Composable
fun SelectRow(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = Dimens.gapXs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.weight(1f),
        )
        RadioButton(selected = selected, onClick = onClick)
    }
}

/** 带滑杆的设置项：标题 + 当前数值 + 滑杆（放在 SectionCard 里用） */
@Composable
fun SliderRow(
    label: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    valueText: String,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    onValueChangeFinished: (() -> Unit)? = null,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = valueText,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        }
        Slider(
            value = value.coerceIn(valueRange.start, valueRange.endInclusive),
            onValueChange = onValueChange,
            onValueChangeFinished = onValueChangeFinished,
            valueRange = valueRange,
            colors = SliderDefaults.colors(
                thumbColor = MaterialTheme.colorScheme.primary,
                activeTrackColor = MaterialTheme.colorScheme.primary,
                inactiveTrackColor = MaterialTheme.colorScheme.outlineVariant,
            ),
        )
    }
}

/** 空状态：列表没有数据时显示。自定义背景下若直接放在壁纸上会自动垫一块玻璃 */
@Composable
fun EmptyState(
    icon: ImageVector,
    title: String,
    hint: String,
    modifier: Modifier = Modifier,
) {
    val onCustomBackground = LocalCustomBackgroundLuma.current != null
    val showPlate = onCustomBackground && !LocalInsideGlassCard.current
    val contentColor = if (onCustomBackground) {
        MaterialTheme.colorScheme.onSurfaceVariant
    } else {
        MaterialTheme.colorScheme.outline
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (showPlate) {
                    Modifier
                        .liquidGlass(MaterialTheme.shapes.large)
                        .padding(Dimens.cardPadding)
                } else {
                    Modifier.padding(vertical = Dimens.gapXl)
                }
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Dimens.gapSm),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(Dimens.emptyIconSize),
            tint = contentColor,
        )
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = hint,
            style = MaterialTheme.typography.bodySmall,
            color = contentColor,
        )
    }
}

/** 玻璃描边（给 Dialog 等 Material 组件包边用） */
@Composable
fun glassBorder(): BorderStroke =
    BorderStroke(Dimens.glassBorderWidth, MaterialTheme.colorScheme.outlineVariant)