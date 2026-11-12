# 播放器界面方案（2026-11-12）

核查了以下可复用方案：

- [AndroidX Media3 PlayerView / PlayerControlView](https://github.com/androidx/media)：官方原生控件，时间轴、播放暂停、快进后退、自动隐藏、无障碍与播放器状态同步由现有组件负责。Apache 2.0。
- [Just Player](https://github.com/moneytoo/Player)：同样基于 Media3，参考其全屏和收纳次要操作的交互；没有复制其源码或引入本地媒体库功能。
- [Next Player](https://github.com/anilbeesetti/nextplayer)：参考其简洁播放器布局；未复制 GPL 实现。
- [GSYVideoPlayer](https://github.com/CarGuo/GSYVideoPlayer)：提供成熟控制器和手势，但更换底层封装会增加与现有 MediaSession/后台服务的整合范围，因此本次使用现有 Media3。

0.4.0 以官方控制器布局为基础修改，保留三个操作区域：顶部返回/标题/更多、中央播放及跳转、底部时间轴/画质/倍速/锁定/旋转。后台、仅音频、画中画、方向、视频信息与停止收进底部面板。控件随播放自动隐藏，视频占满窗口；手势仅从视频空白处开始，不截获按钮或时间轴。

改编声明保留在 `cloud_player_controls.xml`，Apache 2.0 授权与声明随 APK 放入 `assets/licenses/AndroidX-Media3.txt`。


## 0.5.0 直接图标操作

用户要求取消二级“更多”面板，本版将后台播放、仅音频、画中画、自动方向、信息与停止放到播放器控制栏；画质与速度为图标入口，切换参数仍用选择面板。图标来自 [Google Material Icons](https://github.com/google/material-design-icons)，选用 queue_play_next、headset、picture_in_picture_alt、screen_rotation、info_outline、stop、high_quality、speed、lock_open。已将SVG路径转换为原生VectorDrawable，授权和声明位于APK的 assets/licenses/Google-Material-Icons.txt，调研原图保留在 research/material-icons/。

长按滑动按0.1倍速取整，8dp的小幅移动不改变速度，一屏宽度约对应1.5倍速变化（此前为5倍速）。数值提示固定一位小数，松手恢复原倍速。
