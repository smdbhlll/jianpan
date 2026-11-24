# 简盘 0.8.13 分享来源图标验证

百度网盘图标取自[官网品牌资源](https://nd-static.bdstatic.com/m-static/wp-brand/img/logo-pan.6af52c5e.png)，115 图标直接提取自[官网 favicon](https://115.com/favicon.ico) 内的 PNG。两者随 APK 提供，保持原始像素和透明度，未使用主题着色。

Android 16 模拟器从 0.8.12 覆盖安装正式包（`dev.jianpan.unified`，versionCode 38），首次安装时间不变。联网搜索一次 `Python`，两种标志出现在同一列表；切换浅色和深色主题后，按无障碍名称定位两个图标，并将截图区域与缩放后的官方原图比对，四项原色比对均通过。模拟账号保存流程的设备专项测试通过，未向真实网盘写入文件，未执行全量测试。

安装包通过 v2 签名和 16 KB 对齐检查。交付 `/gdrive/简盘-0.8.13-主分支-官方网盘图标.apk`，96,608,747 字节，读回 SHA-256 为 `22b20852664cfde59f55319091986b34d165af88ce1d24bb0fe6dcca7bb7e445`，与本地一致。截图及日志位于 `verification/unified-0.8.13/`，测试进程已关闭。
