# ACE

**在手机上运行 Windows Mobile 和 Windows CE。**

## 演示

安卓真机运行 ACE 的演示：

https://github.com/user-attachments/assets/9363c829-21b4-477c-b5fc-3376c438aa83

ACE 基于 [CE/WM](https://github.com/erhoof/cewm) 和 [CERF](https://github.com/gweslab/cerf)，可在 Android 和 Aurora OS 上模拟经典掌上设备。源码位于 [likecq/cewm](https://github.com/likecq/cewm)。仓库和公开构建都不包含 ROM 镜像。

## 本次优化

相对上游 CE/WM，这一版主要做了这些调整：

- 应用名称改为 **ACE**，启动图标改为当前圆形标志。
- 启动器增加中文界面。关于页可选择中文、英文、俄文或跟随系统；中文系统默认显示中文。
- 关于页补充作者说明：By like，四川酷赛科技有限公司。
- 客机支持中文显示。英文 Windows CE 可通过字体链接显示中文，避免打开中文程序后文字空白。
- Android 启动时会挑选系统里真正能用的中文字体。遇到只有 CFF2 字形的字体时跳过，避免 Android 15 上启动即闪退。
- Android 原生库按 16 KB 页对齐，兼容使用 16 KB 页面的 Android 15 设备。
- 增加手机相机扫码。使用 zxing-cpp 识别条码和二维码，识别成功后把完整内容一次性送入当前输入框，并自动回车。
- 扫码界面支持连续识别和点击对焦。二维码优先在画面中心识别，并提高预览分辨率；必要时改用备用二值化和去噪。
- 扫码后的网络等待做了唤醒处理，粘贴完成后不必再空等下一次轮询。
- 客机运行界面增加扫码按钮，下方是较小的回车按钮。
- 保留屏幕输入法，可向客机送入中文。
- 虚拟机声音默认开启。
- 关机按钮改为彻底关闭 CE。拨号、挂断键分别用于重启和关机，房子键返回 CE 桌面。
- CE 空闲循环改为等待，降低桌面空转时的占用。
- 首次启动完成后保留可恢复镜像。之后再次启动直接恢复，不再重复冷启动和字体复位。

## 可以做什么

- 运行 Microsoft Device Emulator 镜像，以及已支持的 ASUS P525、Compaq iPAQ、HP Jornada 720 和 Siemens SIMpad 系统。
- 在空的启动器里一键安装 **Windows Mobile 6.1.4 QVGA**，也可以从在线目录选择其他镜像，或导入自己的 ROM。
- 分别保存和恢复每一台虚拟机。Device Emulator 可用 **软复位** 重启，同时保留内存中的用户数据。
- 保持 ROM 原始宽度，并把客机画面扩展到铺满手机。新建的 Device Emulator 虚拟机默认这样做。
- 通过 Guest Additions 使用共享文件夹、NAT 网络和画面尺寸调整。可选的 HTTP 代理能让旧版客机浏览器访问 HTTPS 页面。
- 使用屏幕导航键，或 ASUS P525 的 T9 键盘。
- 在 Android 上打开相机扫码，把条码或二维码内容送进当前客机输入框，并发送回车。

新建的 Device Emulator 虚拟机默认启用 Unicorn JIT。其他设备类型使用解释器，这些机型的 JIT 保持关闭。已有虚拟机会继续使用原来保存的 CPU 选项。

## 在 Android 上安装

安装包面向 **Android 8.0 及以上的 64 位 ARM 设备**。请从本仓库自行构建，安装后打开 ACE。

第一次进入时，可点 **安装 WM 6.1.4 QVGA**。应用会下载、校验、解包并创建虚拟机。也可以点 **创建虚拟机** 导入镜像，或浏览目录。ROM 不随安装包或本仓库提供，镜像权利归原权利人所有。

Android 的 **所有文件访问** 权限用于让 ROM 浏览器读取下载目录，并把该目录共享给客机。应用自己的虚拟机存储不需要这项权限。启动时不会申请电话状态权限。真实蜂窝通话仍是实验功能，需要在 **关于 → 电话 / WM 通话** 里单独打开，并申请通话权限和默认电话角色。短信尚未实现。

## 已保存的机器和恢复

每台虚拟机都有自己的目录，里面是 ROM、设置、已保存的机器状态和 `Storage` 共享文件夹。Android 上这些内容位于应用外部文件目录下的 `Documents/CEWM`；Aurora 上位于 `~/Documents/CEWM`。

Device Emulator 客机卡住时，回到启动器使用 **软复位**。**清除数据** 会丢掉已保存的机器并重新开始。ASUS P525 上的 **清除 NAND** 会把可写存储恢复成空白镜像。使用这两种清除操作前，请先备份虚拟机目录。卸载 Android 应用或清除其数据，也会删除应用自己的虚拟机。

软复位会保留内存，但不能修复已经损坏的客机文件系统。Device Emulator 目前通过整机快照保存用户数据，而不是单独的 NAND 镜像。

## 用 Gradle 构建

需要 Linux、**JDK 17**、**Gradle 8.1.1**、Android SDK platform **34**、NDK **r27c**、CMake、Ninja 和 Git。Gradle 会在原生库和运行资源准备好之后打包 Android 应用。构建配置在 `app/android`。仓库不提交辅助构建脚本和本机 SDK 设置。

克隆项目和 SDL2 依赖：

```sh
git clone --recurse-submodules https://github.com/likecq/cewm.git
cd cewm
mkdir -p ../android-ports
git clone https://github.com/savegame/SDL.git ../android-ports/SDL
git -C ../android-ports/SDL checkout c27776d4ee8055e9a1e543b21eb43e71983ebea6

export JAVA_HOME=/path/to/jdk-17
export ANDROID_HOME=/path/to/android-sdk
export ANDROID_NDK=/path/to/android-ndk-r27c
```

构建打过补丁的 Unicorn 2.1.4。请使用新的检出目录，这样补丁只应用一次：

```sh
git clone --branch 2.1.4 --depth 1 https://github.com/unicorn-engine/unicorn.git /tmp/cewm-unicorn
# 在 ACE 仓库根目录执行：
git -C /tmp/cewm-unicorn apply "$PWD/app/engine/unicorn-fast.patch" "$PWD/app/engine/unicorn-cewm.patch"
cmake -S /tmp/cewm-unicorn -B /tmp/cewm-unicorn-build -G Ninja   \
  -DCMAKE_TOOLCHAIN_FILE="$ANDROID_NDK/build/cmake/android.toolchain.cmake" \
  -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-26 \
  -DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON -DUNICORN_ARCH=arm \
  -DUNICORN_BUILD_TESTS=OFF -DBUILD_SHARED_LIBS=OFF \
  -DCMAKE_POSITION_INDEPENDENT_CODE=ON -DCMAKE_BUILD_TYPE=Release \
  -DCMAKE_INSTALL_LIBDIR=lib -DCMAKE_INSTALL_PREFIX="$PWD/app/build/unicorn-prefix"
cmake --build /tmp/cewm-unicorn-build -j1
cmake --install /tmp/cewm-unicorn-build
```

构建原生库并准备应用资源：

```sh
cmake -S app -B app/build/android -G Ninja   \
  -DCMAKE_TOOLCHAIN_FILE="$ANDROID_NDK/build/cmake/android.toolchain.cmake" \
  -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-26 \
  -DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON -DCMAKE_BUILD_TYPE=Release \
  -DCEWM_UNICORN_DIR="$PWD/app/build/unicorn-prefix"
cmake --build app/build/android -j1 --target cewm SDL2
mkdir -p app/android/app/libs/arm64-v8a app/android/app/src/main/assets
cp app/build/android/libmain.so app/android/app/libs/arm64-v8a/
cp app/build/android/SDL2/libSDL2.so app/android/app/libs/arm64-v8a/
cp -r app/runtime app/android/app/src/main/assets/
(cd app/runtime && find . -type f | sed 's|^\./||') > app/android/app/src/main/assets/runtime.lst
```

然后用 Gradle 构建 APK：

```sh
gradle -p app/android --no-daemon --max-workers=1 assembleDebug
```

结果是 `app/android/app/build/outputs/apk/debug/app-debug.apk`。这里使用 Android 调试签名。正式签名密钥不要放进仓库。发布页附带的完整源码包还包含 SDL2 和打过补丁的 Unicorn；直接使用其中的 Unicorn 源码，不要再次打补丁。

移植后的 CERF、libCerfEngine 和 dynarmic 以 Git 子模块固定，并放在本仓库的 `vendor/cerf`、`vendor/libcerfengine` 和 `vendor/dynarmic` 分支。Dear ImGui、libslirp 和 curl 头文件位于 `app/third_party`。

## 状态

Android 安装和启动器行为已在 Pixel 8 上验证。本地测试覆盖 CPU/MMU 行为、调制解调器解析、语言和设置策略、快照，以及 Device Emulator 热重启。兼容性取决于 ROM 和主板。真实蜂窝通话、设备相关输入和空闲耗电仍需要更多机型验证。

提交问题时，请写明设备、Android/Aurora 版本、主板和 ROM 版本、是否启用 Guest Additions 和 JIT，以及复现步骤。不要上传 ROM 或私有客机数据。

## 致谢和许可

原项目由 **Pavel Bibichenko**（[@erhoof](https://github.com/erhoof)）创建。感谢 **@sashikknox** 提供 Dear ImGui 启动器模板。本分支的优化和关于页作者说明为 By like、四川酷赛科技有限公司。

构建使用了 CERF / libCerfEngine、Unicorn、dynarmic、libslirp、Dear ImGui 和 SDL2。见 [LICENSE](LICENSE) 和 [THIRD_PARTY_NOTICES](THIRD_PARTY_NOTICES)。启用 Unicorn 的 Android 版本按 GPLv2 分发；第三方组件保留各自的声明。Windows Mobile、Windows CE 和设备固件不在本项目许可范围内。
