# FileCleaner 无效文件清理

构建 APK:
1. 用 Android Studio 打开本目录,等待 Gradle 同步。
2. Build > Build APK(s) -> app/build/outputs/apk/debug/app-debug.apk

扫描规则:
- 空文件、空文件夹、以 ~ 结尾的文件、.thumbnails 缩略图
- 日志/临时: .log .tmp .temp .bak .old .cache 等,以及名为 log/logs/temp/tmp 的文件夹内文件
- 下载: Download 目录中未完成下载(.crdownload/.part/.download 等)、已下载的 .apk(默认不勾选)
- 重复图片/视频: 先按大小分组,再比对 SHA-1,保留最早的一份,其余列为重复
跳过 Android/ 目录和 .nomedia。
