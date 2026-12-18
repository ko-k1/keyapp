#!/usr/bin/env bash
# Builds KeyApp inside Termux proot. Extra arguments are Gradle tasks/flags;
# default: testDebugUnitTest assembleDebug.
set -euo pipefail

export ANDROID_HOME=${ANDROID_HOME:-$HOME/android-sdk}
export ANDROID_SDK_ROOT=$ANDROID_HOME
export PATH=$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/platform-tools:$PATH

if ! command -v java >/dev/null; then
  echo "Java not found. Install: apt install -y openjdk-17-jdk"
  exit 1
fi

if ! command -v sdkmanager >/dev/null; then
  echo "sdkmanager not found. Install Android commandline-tools first. See README.md"
  exit 1
fi

# Not `yes | sdkmanager`: with pipefail, `yes` dying of SIGPIPE once
# sdkmanager stops reading fails the pipeline (exit 141) and set -e exits.
sdkmanager --licenses < <(yes) >/dev/null
sdkmanager "platform-tools" "platforms;android-35" "build-tools;35.0.0"

# The aapt2 that AGP downloads is x86_64-only. On aarch64 use a native one:
# $AAPT2 if set, else the first candidate that actually runs.
extra=()
if [[ -n "${AAPT2:-}" ]]; then
  extra+=("-Pandroid.aapt2FromMavenOverride=$AAPT2")
elif [[ "$(uname -m)" == "aarch64" ]]; then
  for candidate in \
      "$ANDROID_HOME/build-tools/35.0.0/aapt2" \
      /data/data/com.termux/files/usr/bin/aapt2 \
      "$(command -v aapt2 || true)"; do
    if [[ -n "$candidate" && -x "$candidate" ]] && "$candidate" version >/dev/null 2>&1; then
      extra+=("-Pandroid.aapt2FromMavenOverride=$candidate")
      break
    fi
  done
  if [[ ${#extra[@]} -eq 0 ]]; then
    echo "No runnable aarch64 aapt2 found. Install one (Termux: pkg install aapt2) or set AAPT2=/path/to/aapt2."
    exit 1
  fi
fi

if [[ $# -eq 0 ]]; then
  set -- testDebugUnitTest assembleDebug
fi
./gradlew ${extra[@]+"${extra[@]}"} "$@"
