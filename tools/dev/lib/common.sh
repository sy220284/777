say() { printf '[777-toolchain] %s\n' "$*"; }
ok() { printf '[777-toolchain] [OK] %s\n' "$*"; }
warn() { printf '[777-toolchain] [WARN] %s\n' "$*" >&2; }
manual() { printf '[777-toolchain] [MANUAL] %s\n' "$*" >&2; }
fail() { printf '[777-toolchain] [MISSING] %s\n' "$*" >&2; }

repo_root() {
  local candidate="$SCRIPT_DIR/../.."
  # Checkout identity must not depend on the workflow under test. A standalone
  # bootstrap has tools/dev and docs only, even when invoked from another repo.
  if [ -f "$candidate/settings.gradle.kts" ] || [ -f "$candidate/app/build.gradle.kts" ] ||
      [ -d "$candidate/.github/workflows" ]; then
    (cd "$candidate" && pwd)
  fi
}

# Validate every setup job, not merely the first matching pin in the file.
check_workflow_inputs() {
  local workflow="$1" node="$2"
  [ -f "$workflow" ] || { fail "缺少工具链工作流：$workflow"; return 1; }
  awk -v java="$BUILD_JDK_MIN_MAJOR" -v node="$node" -v platform="$ANDROID_PLATFORM_PACKAGE" \
      -v tools="build-tools;$ANDROID_BUILD_TOOLS" '
    function problem(field) {
      print FILENAME ": " field " 缺失或与工具链版本清单不一致" > "/dev/stderr"
      failed = 1
    }
    $1 == "java-version:" || $1 == "node-version:" || $1 == "packages:" {
      field = $1
      seen[field]++
      sub(/#.*/, "")
      gsub(/["\047]/, "")
      if (field == "packages:") {
        platform_ok = tools_ok = 0
        for (i = 2; i <= NF; i++) {
          if ($i == platform) platform_ok = 1
          if ($i == tools) tools_ok = 1
        }
        if (!platform_ok || !tools_ok) problem(field)
      } else {
        expected = (field == "java-version:" ? java : node)
        if (expected != "" && (NF != 2 || "v" $2 != "v" expected)) problem(field)
      }
    }
    END {
      if (!seen["java-version:"]) problem("java-version")
      if (!seen["packages:"]) problem("packages")
      if (node != "" && !seen["node-version:"]) problem("node-version")
      exit failed
    }
  ' "$workflow"
}

self_test() {
  local root toolchain
  root="$(repo_root)"
  if [ -z "$root" ]; then
    say "独立 bootstrap 未附带项目源码，跳过仓库基线一致性检查"
    return 0
  fi

  grep -Fq "minSdk = $ANDROID_MIN_API" "$root/app/build.gradle.kts" || { echo "ANDROID_MIN_API 与 app/build.gradle.kts 不一致" >&2; return 1; }
  grep -Fq "compileSdk = $ANDROID_COMPILE_API" "$root/app/build.gradle.kts" || { echo "ANDROID_COMPILE_API 与 app/build.gradle.kts 不一致" >&2; return 1; }
  grep -Fq "buildToolsVersion = \"$ANDROID_BUILD_TOOLS\"" "$root/app/build.gradle.kts" || { echo "ANDROID_BUILD_TOOLS 与 app/build.gradle.kts 不一致" >&2; return 1; }
  grep -Fq "buildToolsVersion = \"$ANDROID_BUILD_TOOLS\"" "$root/harness-device-android/build.gradle.kts" || { echo "ANDROID_BUILD_TOOLS 与 harness-device-android/build.gradle.kts 不一致" >&2; return 1; }
  grep -Fq "JavaVersion.VERSION_$JVM_TARGET" "$root/app/build.gradle.kts" || { echo "JVM_TARGET 与 app/build.gradle.kts 不一致" >&2; return 1; }
  grep -Fq "gradle-$GRADLE_VERSION-bin.zip" "$root/gradle/wrapper/gradle-wrapper.properties" || { echo "Gradle 版本与 Wrapper 不一致" >&2; return 1; }
  grep -Fq "agp = \"$AGP_VERSION\"" "$root/gradle/libs.versions.toml" || { echo "AGP_VERSION 与版本目录不一致" >&2; return 1; }
  grep -Fq "kotlin = \"$KOTLIN_VERSION\"" "$root/gradle/libs.versions.toml" || { echo "KOTLIN_VERSION 与版本目录不一致" >&2; return 1; }
  toolchain="$root/.github/workflows/dev-toolchain.yml"
  check_workflow_inputs "$root/.github/workflows/android-capability-contract.yml" "" || return 1
  check_workflow_inputs "$toolchain" "$NODE_MIN_MAJOR" || return 1
  # The package job consumes the manifest values directly, not another literal pin.
  [[ -n "$ACTIONLINT_VERSION" && "$ACTIONLINT_LINUX_X64_SHA256" =~ ^[[:xdigit:]]{64}$ ]] &&
    grep -Fq 'actionlint_${ACTIONLINT_VERSION}_linux_amd64.tar.gz' "$toolchain" &&
    grep -F '"$ACTIONLINT_LINUX_X64_SHA256"' "$toolchain" | grep -Fq 'sha256sum -c -' ||
    { fail "actionlint 版本或 SHA-256 校验未接入 dev-toolchain.yml"; return 1; }
  ok "工具链版本清单与当前 app / CI / Gradle 基线一致"
}

detect_host_arch() {
  if [ "$(uname -s)" != Linux ]; then
    echo "[777-toolchain] 本地产物只支持 Linux / WSL；Windows 请使用 WSL2 Ubuntu。" >&2
    return 2
  fi
  case "$(uname -m)" in
    x86_64|amd64) ARCH_KIND=x64 ;;
    aarch64|arm64) ARCH_KIND=arm64 ;;
    *) echo "[777-toolchain] 暂不支持 CPU 架构：$(uname -m)" >&2; return 2 ;;
  esac
}

java_major() {
  "$1/bin/java" -version 2>&1 | sed -n 's/.*version "\([0-9][0-9]*\).*/\1/p' | head -n 1
}

find_compatible_java_home() {
  local candidates=() home major
  if [ -n "${JAVA_HOME:-}" ] && [ -x "${JAVA_HOME}/bin/java" ]; then
    candidates+=("$JAVA_HOME")
  fi
  if [ -n "${DEV777_TOOLS_ROOT:-}" ] && [ -d "${DEV777_TOOLS_ROOT}/jdk" ]; then
    candidates+=("${DEV777_TOOLS_ROOT}/jdk")
  fi
  if [ -d /usr/lib/jvm ]; then
    while IFS= read -r path; do candidates+=("$path"); done < <(
      find /usr/lib/jvm -mindepth 1 -maxdepth 1 \( -type d -o -type l \) | sort
    )
  fi
  for home in "${candidates[@]}"; do
    [ -x "$home/bin/java" ] && [ -x "$home/bin/javac" ] || continue
    major="$(java_major "$home")"
    if [[ "$major" =~ ^[0-9]+$ ]] && [ "$major" -ge "$BUILD_JDK_MIN_MAJOR" ]; then
      printf '%s\n' "$home"
      return 0
    fi
  done
  if command -v javac >/dev/null 2>&1; then
    home="$(dirname "$(dirname "$(readlink -f "$(command -v javac)")")")"
    major="$(java_major "$home")"
    if [[ "$major" =~ ^[0-9]+$ ]] && [ "$major" -ge "$BUILD_JDK_MIN_MAJOR" ]; then
      printf '%s\n' "$home"
      return 0
    fi
  fi
  return 1
}

node_major() {
  "$1" -p 'process.versions.node.split(".")[0]' 2>/dev/null
}

required_host_commands() {
  printf '%s\n' bash curl gpgv python3 dpkg-deb readelf sha256sum tar gzip git find awk sed grep head tr cat cp rm mkdir
}
