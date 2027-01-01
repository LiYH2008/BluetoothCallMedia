# 蓝牙通话媒体保音量

<img src="docs/logo.svg" width="108" alt="蓝牙通话媒体保音量 Logo">

这是一个 LSPosed 测试模块，最低 Android 12。它在系统框架中读取 Android 音频策略的输出设备。当通话和媒体策略都指向同一副蓝牙耳机时，它跳过该媒体用途的通话静音，也会跳过由语音通话触发、针对媒体或游戏音频焦点的系统自动压低音量。

**测试适配范围为 Android 12 及以上（API 31+）。Android 12 以下暂未测试，当前 APK 的最低安装版本为 Android 12。**

## 真机测试结果

| 安卓设备与耳机的 LE Audio 支持情况 | 通话期间的实测结果 |
| --- | --- |
| 双方都支持并使用 LE Audio | 音乐保持立体声，通话音频正常。 |
| 任意一端不支持 LE Audio，或两端均不支持 | 音量同步正常，立体声不生效。 |

## 安装与验证

1. 从 [GitHub Releases](https://github.com/LiYH2008/BluetoothCallMedia/releases) 下载并安装对应版本的 APK。本地构建的 APK 位于 `dist/`。
2. 在 LSPosed 管理器启用「蓝牙通话媒体保音量」，只勾选「系统框架」（System Framework），然后重启。
3. 连接耳机，先播放媒体，再用同一种通话方式做启用前后的对比。保持媒体和通话音量档位一致。需要验证微信、QQ 或运营商电话时，分别测试。
4. 在 LSPosed 模块日志搜索 `BluetoothCallMedia`。`hook installed` 表示已挂钩，`Preserved media volume` 表示对应逻辑触发。每种触发日志每次开机最多记录一次。
5. 需要恢复原行为时，在 LSPosed 禁用此模块并重启。

## 通话诊断（0.2.0）

在启动器打开「蓝牙通话媒体保音量」。连接耳机、播放媒体并发起通话，再点「刷新诊断」。页面显示系统框架是否回应、两个挂钩的安装状态，以及本次开机各自最近一次路由判定。判定基于音频策略，无法确认耳机实际收到的编码、声道和响度。打开页面前发生的判定也可以查看。

点「复制诊断报告」可复制模块版本、Android 版本、路由类型和处理原因。报告不包含耳机名称、蓝牙地址、来电号码、通话应用或录音。记录保存在系统进程内存中，重启后清除。

上表是已有版本的真机测试结果。0.2.0 的诊断页面和报告复制已通过真机验证。

## 音量和音质

模块保留媒体原档位，实际响度还受音源、播放器和耳机影响。如果播放器自行暂停或降音量，或者 ROM 的底层混音器进行了衰减，效果需要分别排查。来电静音触发时如果通话路由还没有切到蓝牙，该次沿用系统行为。

经典蓝牙通话使用 HFP/SCO 时，系统可能挂起 A2DP，耳机不会因此获得立体声。手机、耳机和通话路径共同支持 LE Audio 时，才有机会在使用耳机麦克风时保留更高质量的双向音频。通话本身的声道还取决于语音源。 [AOSP 音频路由源码](https://android.googlesource.com/platform/frameworks/av/+/refs/heads/android16-qpr2-release/services/audiopolicy/managerdefault/AudioPolicyManager.cpp) · [Android LE Audio 文档](https://developer.android.com/develop/connectivity/bluetooth/ble-audio/overview)

## 本地构建

需要 Windows PowerShell、JDK、Android SDK Platform 35、Build Tools 35.0.1 和 [Xposed API 82](https://api.xposed.info/de/robv/android/xposed/api/82/api-82.jar)。脚本在本机创建调试签名密钥并验证输出 APK。

```powershell
.\build.ps1 -Jdk 'D:\path\to\jdk' `
  -AndroidJar 'D:\path\to\android-sdk\platforms\android-35\android.jar' `
  -BuildTools 'D:\path\to\android-sdk\build-tools\35.0.1' `
  -XposedApiJar 'D:\path\to\xposed-api-82.jar'
```
