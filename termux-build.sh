#!/data/data/com.termux/files/usr/bin/bash
# =====================================================================
# 在 Termux 中编译 PinyinIME 为 APK
#
# 用法：
#   1. 把 PinyinIME 整个文件夹放进手机（解压 PinyinIME.zip 到任意目录）
#   2. 打开 Termux，执行：  bash /路径/PinyinIME/termux-build.sh
#
# 已知坑（重要）：
#   Android SDK 的 aapt2 是 x86_64 电脑二进制，手机 arm64 直接运行会报
#   "cannot execute binary file: Exec format error"。
#   若第 5 步因此失败，见脚本末尾的 "aapt2 解决方案"。
# =====================================================================
set -e

PROJECT_DIR="$(cd "$(dirname "$0")" && pwd)"
PREFIX=/data/data/com.termux/files/usr

echo "==> [1/6] 安装 openjdk-17 wget unzip"
pkg update -y >/dev/null
pkg install -y openjdk-17 wget unzip >/dev/null

export JAVA_HOME=$PREFIX/opt/openjdk-17
export PATH=$JAVA_HOME/bin:$PATH
echo "    Java: $(java -version 2>&1 | head -1)"

echo "==> [2/6] 下载 Android cmdline-tools"
SDK=$HOME/android-sdk
mkdir -p "$SDK/cmdline-tools"
if [ ! -d "$SDK/cmdline-tools/latest" ]; then
  cd "$SDK/cmdline-tools"
  wget -q https://dl.google.com/android/repository/commandlinetools-linux-11076708_latest.zip -O clt.zip
  unzip -q clt.zip && mv cmdline-tools latest && rm clt.zip
fi
export ANDROID_HOME=$SDK
export PATH=$ANDROID_HOME/cmdline-tools/latest/bin:$PATH

echo "==> [3/6] 接受许可并安装 SDK 组件 (android-34, build-tools-34)"
yes | sdkmanager --licenses >/dev/null 2>&1 || true
sdkmanager "platform-tools" "platforms;android-34" "build-tools;34.0.0" >/dev/null

# 写入环境变量，下次开 Termux 直接可用
grep -q "PinyinIME env" $HOME/.bashrc 2>/dev/null || cat >> $HOME/.bashrc <<'EOF'

# PinyinIME env
export JAVA_HOME=/data/data/com.termux/files/usr/opt/openjdk-17
export ANDROID_HOME=$HOME/android-sdk
export PATH=$JAVA_HOME/bin:$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/platform-tools:$PATH
EOF

echo "==> [4/6] 架构检查"
echo "    设备架构: $(uname -m)"
echo "    ⚠️  若编译报 'cannot execute binary file'，多半是 aapt2 架构问题，见脚本末尾。"

echo "==> [5/6] 编译 APK（首次会下载几百 MB 依赖，请耐心等待）"
cd "$PROJECT_DIR"
chmod +x gradlew
./gradlew :app:assembleDebug

echo "==> [6/6] 完成！"
APK="$PROJECT_DIR/app/build/outputs/apk/debug/app-debug.apk"
ls -la "$APK"
echo
echo "用手机文件管理器打开这个 apk 安装即可。"
echo "安装前需在 系统设置 → 应用 → 特殊访问 → 安装未知应用 中允许 Termux/文件管理器。"
echo
echo "================================================================"
echo "aapt2 解决方案（仅当第 5 步因 aapt2 报错时执行）："
echo "  pkg install -y qemu-user-x86-64"
echo "  然后给 aapt2 做个翻译包装："
echo "    AAPT2=\$ANDROID_HOME/build-tools/34.0.0/aapt2"
echo "    mv \$AAPT2 \$AAPT2.real"
echo "    printf '#!/data/data/com.termux/files/usr/bin/sh\nexec qemu-x86_64 \"\$0.real\" \"\$@\"\n' > \$AAPT2"
echo "    chmod +x \$AAPT2"
echo "  之后重新跑本脚本。注意 qemu 翻译会让编译变慢。"
echo "================================================================"
