# KeyApp

Offline Android keyboard with raw US QWERTY and Japanese 12-key flick input.

## Features

- English QWERTY with offline suggestions: completions, typo fixes and next
  words, plus optional auto-correction (off by default, undone by backspace)
- Japanese 12-key flick input with local Mozc kana-to-kanji conversion; a small
  language model picks the better sentence among Mozc's own candidates (can be
  switched off)
- Candidate strip that a swipe down (or its arrow) opens into a grid over the
  keys, and local adaptive learning
- Automatic private mode for sensitive fields plus a manual privacy toggle
- Clipboard paste panel: the last 30 texts of up to 10,000 characters, each kept
  for 24 hours
- Nothing is backed up to the cloud or transferred to a new phone
- Glass look: one sheet that blurs the app behind it (Android 12 and later,
  where the device allows blur; solid otherwise), light and dark themes,
  adjustable transparency
- Safe kana-only entry when Mozc assets are unavailable

No network permission or runtime download is used. Mozc is pinned to
`e5f1494923a0a624d01f19c50d57bbdfa03ea5ba`, with the dictionary of
`12158a2d9f822f9ce259e8bd95925b6d886654f0` (newer engines no longer offer
particles after a word). The dictionary is extended with
485,000 names and terms from the Mozc UT dictionaries (sources and licenses in
`app/src/main/assets/NOTICE.txt`). On an x86_64 Linux builder,
run `scripts/refresh-mozc-prebuilts.sh` to rebuild and verify `libmozc.so`
and `mozc.data` before normal distribution builds. The data alone also builds
on arm64, with `scripts/build-mozc-data.sh`.

The model that chooses between Mozc's conversions,
`app/src/main/assets/ranker/ranker.lm`, is made from Mitsume v1 nano by
`scripts/build-ranker-model.py`. The code that runs it is `native/ranker.c`;
after a change there, `scripts/build-ranker.sh` rebuilds `libranker.so` (clang of
the NDK or of Termux). It exists for arm64 only. Without it, Mozc's order stays.

The English model `app/src/main/assets/english/en_US.model` is built by
`scripts/build-english-model.py`; its header names the input files, their
licenses and the file format.

## Build in Termux proot Ubuntu

```bash
apt update
apt install -y openjdk-17-jdk git wget unzip zip curl
mkdir -p ~/android-sdk/cmdline-tools
cd ~/android-sdk/cmdline-tools
wget https://dl.google.com/android/repository/commandlinetools-linux-13114758_latest.zip -O cmdline-tools.zip
unzip cmdline-tools.zip
mv cmdline-tools latest
cat >> ~/.bashrc <<'ENV'
export ANDROID_HOME=$HOME/android-sdk
export ANDROID_SDK_ROOT=$ANDROID_HOME
export PATH=$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/platform-tools:$PATH
ENV
source ~/.bashrc
yes | sdkmanager --licenses
sdkmanager "platform-tools" "platforms;android-35" "build-tools;35.0.0"
cd keyapp
./build-termux-proot.sh            # = testDebugUnitTest assembleDebug
```

On aarch64 the aapt2 that Gradle downloads cannot run.
`build-termux-proot.sh` finds a native one (SDK build-tools, Termux
`pkg install aapt2`, or `AAPT2=/path/to/aapt2`) and passes it as
`-Pandroid.aapt2FromMavenOverride`. To call `./gradlew` directly, put that
property in `~/.gradle/gradle.properties`; never in the project file, which
CI and x86_64 machines share.

APK output:

```text
app/build/outputs/apk/debug/app-debug.apk
```

## Enable keyboard

Android Settings -> System -> Keyboard -> On-screen keyboard -> Manage keyboards -> KeyApp Keyboard

## Source archive

`scripts/sync-source-archive.sh` writes the tracked source to
`keyapp-source.zip`, for sharing it without git. Git ignores that file. GitHub
offers the same files under Code -> Download ZIP.
