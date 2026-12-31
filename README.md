# 悬浮提词器（Android）

用手机相机拍摄时，把台词以悬浮窗形式显示在相机画面上。支持设置字体大小和滚动速度。

## 功能

- 主界面输入台词，滑杆设置**字体大小（16–96sp）**和**滚动速度（10–200 dp/秒）**，设置自动保存。
- 点击「开始悬浮提词」后，主界面会立刻最小化到后台，随后在任意应用（包括系统相机、抖音相机等）上方显示半透明提词面板。
- 打开悬浮窗后文字**停在开头**，开头前预留**两行空白**；点悬浮条上的「开始」才开始滚动、点「暂停」停住。
- 悬浮控制条可**按住任意位置拖到屏幕任意地方**，条上按钮**开始/暂停、字−/字+、慢/快、关闭**照常点击；**控制条位置会自动记住**，下次打开保持上次的位置。
- 提词面板顶部「≡ 拖这里移动面板」可拖动面板位置；在文字区域**上下滑动可手动回看/快进台词**，松手后从当前位置继续自动滚动。
- 文字自动循环滚动，白色粗体带黑色描边阴影，在明亮/复杂相机画面上也清晰。
- 前台服务保活，避免切到相机后被系统回收。
- 需要「显示在其他应用上层」权限（悬浮窗）。App 本身不调用相机，不会和相机 App 抢占相机。

## 安装使用

1. 把 `dist/提词器-v1.5.0.apk` 传到手机并安装（允许安装未知来源应用；已装旧版可直接覆盖安装）。
2. 打开 App → 点「开启悬浮窗权限」→ 在系统设置里允许「显示在其他应用上层」。
3. 输入台词，调好字体大小和滚动速度，点「开始悬浮提词」。
4. 打开手机相机，文字就会悬浮在取景画面上。用悬浮条上的按钮实时调整。
5. 拍摄结束点悬浮条「关闭」，或在 App 里点「停止悬浮提词」。

## 代码结构

- `app/src/main/java/com/teleprompter/app/MainActivity.java`：设置界面、权限申请、启停服务。
- `app/src/main/java/com/teleprompter/app/TeleprompterService.java`：前台服务 + 两个 `TYPE_APPLICATION_OVERLAY` 窗口（提词面板、控制条）+ `Choreographer` 帧回调滚动。
- `app/src/main/res/`：布局、颜色、主题、图标。
- `build_manual.ps1`：离线构建脚本（aapt2 + javac + d8 + zipalign + apksigner）。
- 本地自签名密钥文件（`teleprompter.keystore` / `keystore.properties`，已加入 `.gitignore`，不提交）；只用于本地安装。

## 构建

需要 Android SDK（platform android-34、build-tools 34.0.0）和 JDK 17。可以使用 Gradle，也可以使用离线脚本：

```powershell
.\build_manual.ps1 -Sdk <Android SDK 路径> -Jdk <JDK 17 路径>
# 产物：dist\提词器-v1.5.0.apk
```

工程保留 Gradle 配置（AGP 8.8.2、compileSdk 34、minSdk 26、纯 Java、无第三方依赖），
在可联网且 Gradle 缓存可写时可直接运行 `gradlew.bat assembleRelease`。

本仓库不包含签名密钥。离线脚本会读取本地 `keystore.properties`，需要你自己创建签名配置：
`storeFile`、`storePassword`、`keyAlias`、`keyPassword`，并把对应的 `.keystore` 文件放在项目根目录。

## 说明

- 部分手机需要在系统设置里给本 App 开启「自启动 / 后台运行」以免提词服务被清理。
- 系统相机、部分相机 App 若在预览界面屏蔽第三方悬浮窗，则文字不会显示（属于系统/相机 App 行为）。
