# FileCleaner 无效/重复文件清理

## 下载安装

已编译好的 APK 在 [Releases · v1.1](https://github.com/HanYeGuGuang/FileCleaner/releases/latest)：

- `FileCleaner-1.1-debug.apk` — 安装包，797 KB，debug 签名，minSdk 24，versionCode 2 / versionName 1.1
- `FileCleaner-1.1-source.zip` — 完整工程源码压缩包，版本号与 APK 一致

```text
https://github.com/HanYeGuGuang/FileCleaner/releases/download/v1.1/FileCleaner-1.1-debug.apk
https://github.com/HanYeGuGuang/FileCleaner/releases/download/v1.1/FileCleaner-1.1-source.zip
```

```bash
adb install -r FileCleaner-1.1-debug.apk
```

## 构建 APK

1. 用 Android Studio 打开本目录，等待 Gradle 同步。
2. Build > Build APK(s) → `app/build/outputs/apk/debug/app-debug.apk`
3. 命令行：`./gradlew assembleDebug`（JDK 17 + Android SDK 34）

两种扫描模式:
- 扫描存储(不含 Android 文件夹): 空文件/空文件夹、日志/临时/备份、Download 未完成下载与 apk、重复图片/视频
- 扫描 Android 文件夹: 额外按类别列出 压缩文件、安装包、txt、图片、视频,并找出无效与重复文件

用顶部下拉框按类别筛选。无效/重复项默认勾选;分类列出的文件默认不勾选。
Android/data、obb 中其他应用的内容默认不勾选(cache 目录除外)。
注意: Android 11+ 系统禁止普通应用读取 Android/data 和 obb,这些目录会显示为"被系统禁止访问"。

## 版本历史
- **v1.1**（2026-12-11）：双模式扫描（普通 / Android 文件夹）、分类筛选与按类别统计，勾选状态独立保存
- **v1.0**（2026-12-11）：首个版本，无效文件 + 重复图片/视频
