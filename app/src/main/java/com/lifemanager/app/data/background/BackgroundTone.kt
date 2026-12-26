package com.lifemanager.app.data.background

/**
 * 自定义背景的「明暗适配」纯逻辑（不依赖 Android / Compose，方便单元测试）：
 *
 * 之前固定用 65% 的主题色遮罩盖住整张壁纸：深色壁纸配白主题会像蒙了一层白雾，
 * 浅色壁纸配黑主题会像蒙了一层黑雾。现在改成：
 * 1. 遮罩只在「壁纸明暗和主题一致」时轻轻加一点同色调空气感（最多约 15%），
 *    壁纸和主题明暗相反时几乎不盖（约 2.5%），保留壁纸原色与通透感；
 * 2. 文字可读性交给玻璃本身：当壁纸明暗和主题相反时，卡片/顶栏/底栏/按钮的玻璃底色
 *    自动抬到可读下限（白主题 + 深色壁纸最高约 84%，黑主题 + 浅色壁纸最高约 90%）；
 *    壁纸和主题一致时下限为 0，完全听设置里的玻璃不透明度滑杆。
 */
object BackgroundTone {
    /** 取不到图片亮度时的中性兜底（中灰） */
    const val DEFAULT_MEAN_LUMA = 0.5f

    /** 壁纸与主题明暗冲突时，主题遮罩只留一丝空气感，几乎看不出来 */
    const val MIN_SCRIM_ALPHA = 0.025f

    /** 壁纸与主题明暗一致时，主题遮罩最多也只叠 15%，不会糊住壁纸 */
    const val MAX_SCRIM_ALPHA = 0.15f

    /** 白主题 + 深色壁纸时，液态玻璃卡片/顶栏/底栏的最高可读性底色下限 */
    const val MAX_GLASS_FLOOR_LIGHT = 0.84f

    /** 黑主题 + 浅色壁纸时，液态玻璃卡片/顶栏/底栏的最高可读性底色下限 */
    const val MAX_GLASS_FLOOR_DARK = 0.90f

    /**
     * 无框文字在壁纸上的黑白切换阈值（按 sRGB 编码亮度）：
     * 黑白在灰底上的对比度交叉点约 0.46；低于它用白字更清楚，高于它用黑字更清楚。
     * 用于母界面问候语等直接浮在壁纸上的文字。
     */
    const val TEXT_LIGHT_THRESHOLD = 0.46f

    /** 根据文字落点附近的壁纸平均亮度（0..1），决定用浅色字（true）还是深色字（false） */
    fun prefersLightText(meanLuma: Float): Boolean =
        meanLuma.coerceIn(0f, 1f) < TEXT_LIGHT_THRESHOLD

    /** 单个 ARGB 像素的感知亮度（0..1，按 sRGB 编码值加权，不做线性化） */
    fun lumaOf(argb: Int): Float {
        val r = (argb shr 16) and 0xFF
        val g = (argb shr 8) and 0xFF
        val b = argb and 0xFF
        return (0.2126f * r + 0.7152f * g + 0.0722f * b) / 255f
    }

    /** 一组 ARGB 像素的平均感知亮度（0..1）；空数组返回中性灰 [DEFAULT_MEAN_LUMA] */
    fun meanLuma(pixels: IntArray): Float {
        if (pixels.isEmpty()) return DEFAULT_MEAN_LUMA
        var sum = 0.0f
        for (pixel in pixels) sum += lumaOf(pixel)
        return (sum / pixels.size).coerceIn(0f, 1f)
    }

    /**
     * 背景图之上跟随主题的遮罩 alpha（配合白色/黑色遮罩色使用）：
     * - 白主题 + 深色壁纸：几乎不盖（2.5%），不会把深色壁纸洗白；
     * - 黑主题 + 浅色壁纸：几乎不盖（2.5%），不会把浅色壁纸压灰；
     * - 白主题 + 浅色壁纸 / 黑主题 + 深色壁纸：给最多 15% 的同色薄雾增加空气感。
     */
    fun scrimAlpha(meanLuma: Float, darkTheme: Boolean): Float {
        val mean = meanLuma.coerceIn(0f, 1f)
        // 壁纸与主题的「同向程度」：白主题看亮度，黑主题看暗度
        val themeAlign = if (darkTheme) 1f - mean else mean
        val t = ((themeAlign - 0.35f) / 0.45f).coerceIn(0f, 1f)
        val eased = smoothStep(t)
        return (MIN_SCRIM_ALPHA + (MAX_SCRIM_ALPHA - MIN_SCRIM_ALPHA) * eased).coerceIn(0f, 1f)
    }

    /**
     * 自定义背景下液态玻璃的底色 alpha 下限（0 表示不干预，仍按滑杆的玻璃不透明度）：
     * - 白主题：壁纸越暗（越需要托住黑字）下限越高，平均亮度 0.05 以下升到约 0.84；
     * - 黑主题：壁纸越亮（越需要压住白字）下限越高，平均亮度 0.80 以上升到约 0.90；
     * - 壁纸明暗与主题同向时下限为 0。
     */
    fun glassFloorAlpha(meanLuma: Float, darkTheme: Boolean): Float {
        val mean = meanLuma.coerceIn(0f, 1f)
        return if (darkTheme) {
            val mismatch = ((mean - 0.35f) / 0.45f).coerceIn(0f, 1f)
            MAX_GLASS_FLOOR_DARK * smoothStep(mismatch)
        } else {
            val mismatch = ((0.50f - mean) / 0.45f).coerceIn(0f, 1f)
            MAX_GLASS_FLOOR_LIGHT * smoothStep(mismatch)
        }
    }

    private fun smoothStep(t: Float): Float = t * t * (3f - 2f * t)
}