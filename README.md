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
| 设置 | 已实现：底部导航显隐、纯白/纯黑主题、12/24 小时制、备份导出/导入（含教程）、关于/开源许可 |

## 自己构建

需要 JDK 17 与 Android SDK（platform 36、build-tools 36.0.0）。

```bash
./gradlew assembleDebug
```

产物在 `app/build/outputs/apk/debug/app-debug.apk`。

> `local.properties` 里 `sdk.dir` 需指向你自己的 Android SDK 目录（该文件不进 git）。

## 开源许可

- 代码：[MIT License](LICENSE)
- 首页问候语字体：科黑体（KeHeiTi），协议为 IPA Font License v1.0，全文见 [`licenses/KeHeiTi-授权协议.txt`](licenses/KeHeiTi-授权协议.txt)