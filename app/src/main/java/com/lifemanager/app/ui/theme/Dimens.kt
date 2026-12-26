package com.lifemanager.app.ui.theme

import androidx.compose.ui.unit.dp

/**
 * 全局尺寸令牌：间距 / 圆角 / 组件高度。
 * 约定：页面与组件里不直接写 dp 数字，统一引用这里；需要新尺寸先在这里加。
 */
object Dimens {
    /** 页面左右/上下边距 */
    val screenHorizontal = 20.dp
    val screenVertical = 16.dp

    /** 间距阶梯：4 / 8 / 12 / 16 / 24 */
    val gapXs = 4.dp
    val gapSm = 8.dp
    val gapMd = 12.dp
    val gapLg = 16.dp
    val gapXl = 24.dp

    /** 卡片 */
    val cardPadding = 16.dp
    val cardCorner = 24.dp
    val itemCorner = 18.dp

    /** 液态玻璃 */
    val glassBlur = 18.dp
    val glassBorderWidth = 1.dp
    val topBarHeight = 56.dp
    val bottomBarHeight = 64.dp

    /** 按钮 / 图标 */
    val buttonHeight = 48.dp
    val iconSize = 24.dp
    val emptyIconSize = 48.dp

    /** 图片：动作卡片缩略图 / 编辑页大图预览（fitness 模块用） */
    val thumbSize = 56.dp
    val imagePreviewHeight = 180.dp

    /** 平板/大屏适配：内容列、液态玻璃弹窗的最大宽度（medium/expanded 档位限制并水平居中；手机 compact 不受影响） */
    val contentMaxWidth = 720.dp
    val dialogMaxWidth = 520.dp

    /** 设置页「背景」区块的预览高度 */
    val backgroundPreviewHeight = 160.dp

    /** 自定义壁纸上无框文字（母界面问候语）的柔和阴影模糊半径 */
    val backdropTextShadowBlur = 12.dp

    /** 开屏文字入场/退场时的轻微位移距离 */
    val splashTextRise = 14.dp
}