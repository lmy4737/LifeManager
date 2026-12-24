# 人生管理器（Life Manager）

一个纯离线的安卓个人管理 App：待办、健身记录、Markdown 文档阅读、私密时长记录，数据只存在你自己的手机上。

- 技术栈：Kotlin + Jetpack Compose + Material 3 + Room（规划中）+ DataStore
- 无网络权限，不收集任何数据
- 最低支持 Android 8.0（API 26）

## 功能进度

| 模块 | 状态 |
|---|---|
| 今日待办 | 规划中（占位页） |
| 健身记录 | 规划中（占位页） |
| Markdown 文档 | 规划中（占位页） |
| 私密记录 | 规划中（占位页） |
| 设置 | 已实现：底部导航显隐、纯白/纯黑主题、液态玻璃不透明度、12/24 小时制、备份导出/导入（含教程）、关于/开源许可 |

## 界面

- 母界面：中间一句随本机时间变化的问候语（系统字体） + 底部一条液态玻璃导航栏
- 点底栏任一项：整页滑入独立子界面（左上角返回箭头、无底部导航），返回时带动画滑回（GPU 合成层平移，300ms 减速曲线，适配高刷新率屏幕）
- 所有卡片、按钮、顶栏、底栏统一为圆角液态玻璃（纯 Compose 绘制：半透明渐变 + 高光描边，不依赖第三方模糊库），可在「设置 → 液态玻璃」调节不透明度
- 本地 JVM 测试：`./gradlew testDebugUnitTest`（Robolectric，无需真机/模拟器即可验证启动与页面跳转）

## 自己构建

需要 JDK 17 与 Android SDK（platform 36、build-tools 36.0.0）。

```bash
./gradlew assembleDebug
```

产物在 `app/build/outputs/apk/debug/app-debug.apk`。

> `local.properties` 里 `sdk.dir` 需指向你自己的 Android SDK 目录（该文件不进 git）。

## 开源许可

[MIT License](LICENSE)