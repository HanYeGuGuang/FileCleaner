# FileCleaner 无效/重复文件清理

## 下载安装

已编译好的 APK 在 [Releases · v2.0](https://github.com/HanYeGuGuang/FileCleaner/releases/latest)：

- `FileCleaner-2.0-debug.apk` — 安装包，1.7 MB，debug 签名，minSdk 24，包名 `com.hanyeguguang.cleaner`，versionCode 6 / versionName 2.0
- `FileCleaner-2.0-source.zip` — 完整工程源码压缩包，版本号与 APK 一致

```text
https://github.com/HanYeGuGuang/FileCleaner/releases/download/v2.0/FileCleaner-2.0-debug.apk
https://github.com/HanYeGuGuang/FileCleaner/releases/download/v2.0/FileCleaner-2.0-source.zip
```

```bash
adb install -r FileCleaner-2.0-debug.apk
```

> 包名已从 `com.example.cleaner` 改为 `com.hanyeguguang.cleaner`，与 1.x 版本不能覆盖安装，需要先卸载旧版。

## 构建 APK

1. 用 Android Studio 打开本目录,等待 Gradle 同步。
2. Build > Build APK(s) -> app/build/outputs/apk/debug/app-debug.apk

一次扫描整个存储(含 Android 文件夹):
- 无效文件: 空文件/空文件夹、日志/临时/备份、Download 未完成下载、log/temp/tmp 目录内文件、Android 内的 cache 目录
- 重复文件: 压缩文件、安装包、txt、图片、视频中内容完全相同的文件
- 按类别列出: 压缩文件、安装包、文本文件、图片、视频

顶部下拉框按类别筛选。无效/重复项默认勾选;分类列出的文件默认不勾选。
Android/data、obb 中其他应用的内容默认不勾选(cache 目录除外)。
注意: Android 11+ 系统禁止普通应用读取 Android/data 和 obb,这些目录会显示为"被系统禁止访问"。

查看功能: 点击列表中的文件名,弹出系统选择器,可用其他应用或浏览器打开(html/txt/图片/视频/压缩包等)。
左侧勾选框用于选择清理项。安装包以 */* 打开,不会直接触发安装。

应用图标: app/src/main/res/mipmap-*/ic_launcher(.png / _round.png),512 预览见 app_icon_512.png

## 版本历史
- **v2.0**（2026-12-12）：包名改为 `com.hanyeguguang.cleaner`（applicationId 变更，需卸载旧版再装）
- **v1.4**（2026-12-12）：加入应用图标（mipmap 各密度 + 512px 原图）
- **v1.3**（2026-12-12）：行内勾选框 + 点击文件名用其他应用查看（FileProvider）
- **v1.2**（2026-12-11）：合并为单按钮全盘扫描
- **v1.1**（2026-12-11）：双模式扫描、分类筛选
- **v1.0**（2026-12-11）：首个版本
