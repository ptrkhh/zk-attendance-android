# zk-attendance-android

Sideloaded Android app (Kotlin, Jetpack Compose) that talks directly to a ZKTeco attendance terminal.
Modules: `:core` (pure Kotlin protocol and rules) and `:app` (Android UI).

## Toolchain (user space, no sudo)

JDK 21 (Temurin) in `~/.local/jdk-21`, Android SDK in `~/Android/Sdk` (platform `android-37.2`, build-tools `37.0.0`).
Command-line tools 24 replace `sdkmanager` with the `android` CLI:
`android --no-metrics sdk install platform-tools platforms/android-37.2 build-tools/37.0.0`.
Add to your shell when building; nothing is written to `~/.bashrc`:

```bash
export JAVA_HOME=$HOME/.local/jdk-21
export ANDROID_HOME=$HOME/Android/Sdk
export PATH=$JAVA_HOME/bin:$ANDROID_HOME/platform-tools:$ANDROID_HOME/cmdline-tools/latest/bin:$PATH
```

## Build

```bash
./gradlew :core:test :app:assembleDebug
```

Versions are pinned in `gradle/libs.versions.toml`. Third-party licences: `THIRD_PARTY_NOTICES.md`.
