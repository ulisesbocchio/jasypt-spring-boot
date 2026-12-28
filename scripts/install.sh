#!/usr/bin/env bash
set -euo pipefail

# Official installer for the jasypt-spring-boot CLI (`jasypt`).
# - Installs non-root by default using XDG directories (~/.local/share/jasypt-cli and ~/.local/bin/jasypt).
# - Verifies SHA-256 checksums and smoke-tests the staged JAR before replacing installed files.
# - Tracks installer-owned files so --uninstall never deletes unrelated user files in DATA_DIR.
# - Requires Java 17+ (no GraalVM native binary required).

REPO="ulisesbocchio/jasypt-spring-boot"
VERSION="${JASYPT_VERSION:-}"
BIN_DIR="${JASYPT_BIN_DIR:-${XDG_BIN_HOME:-$HOME/.local/bin}}"
DATA_DIR="${JASYPT_DATA_DIR:-${XDG_DATA_HOME:-$HOME/.local/share}/jasypt-cli}"
MANIFEST_NAME=".jasypt-installed-jars"
FROM_DIR=""
UNINSTALL=false

usage() {
  cat <<'EOF'
Usage: install.sh [options]

Options:
  --version <ver>     Install a specific release version (e.g. 6.2.1). Defaults to latest release.
  --bin-dir <dir>     Directory for the `jasypt` launcher (default: ~/.local/bin).
  --data-dir <dir>    Directory for the CLI JAR (default: ~/.local/share/jasypt-cli).
  --from-dir <dir>    Install from a local directory containing jasypt-cli-<ver>-exec.jar and .sha256.
  --uninstall         Remove the `jasypt` launcher and installer-owned CLI JARs.
  -h, --help          Show this help message.
EOF
}

log() {
  printf '%s\n' "$*"
}

err() {
  printf 'Error: %s\n' "$*" >&2
}

die() {
  err "$*"
  exit 1
}

while [ "$#" -gt 0 ]; do
  case "$1" in
    --version)
      [ "$#" -ge 2 ] || die "--version requires a value"
      VERSION="$2"
      shift 2
      ;;
    --version=*)
      VERSION="${1#*=}"
      shift
      ;;
    --bin-dir)
      [ "$#" -ge 2 ] || die "--bin-dir requires a value"
      BIN_DIR="$2"
      shift 2
      ;;
    --bin-dir=*)
      BIN_DIR="${1#*=}"
      shift
      ;;
    --data-dir)
      [ "$#" -ge 2 ] || die "--data-dir requires a value"
      DATA_DIR="$2"
      shift 2
      ;;
    --data-dir=*)
      DATA_DIR="${1#*=}"
      shift
      ;;
    --from-dir)
      [ "$#" -ge 2 ] || die "--from-dir requires a value"
      FROM_DIR="$2"
      shift 2
      ;;
    --from-dir=*)
      FROM_DIR="${1#*=}"
      shift
      ;;
    --uninstall)
      UNINSTALL=true
      shift
      ;;
    -h|--help)
      usage
      exit 0
      ;;
    *)
      die "Unknown option: $1 (use --help for usage)"
      ;;
  esac
done

if [ "$UNINSTALL" = true ]; then
  rm -f "$BIN_DIR/jasypt"
  if [ -d "$DATA_DIR" ]; then
    MANIFEST_FILE="$DATA_DIR/$MANIFEST_NAME"
    if [ -f "$MANIFEST_FILE" ]; then
      while IFS= read -r jar_entry; do
        [ -n "$jar_entry" ] || continue
        case "$jar_entry" in
          */*|.*) continue ;;
        esac
        rm -f "$DATA_DIR/$jar_entry"
      done < "$MANIFEST_FILE"
      rm -f "$MANIFEST_FILE"
    else
      # Fallback for installs created before manifest tracking: remove only jasypt-cli JARs
      find "$DATA_DIR" -maxdepth 1 -type f -name 'jasypt-cli-*-exec.jar' -delete
    fi
    rmdir "$DATA_DIR" 2>/dev/null || true
  fi
  log "Uninstalled jasypt from $BIN_DIR/jasypt (owned files cleaned from $DATA_DIR)."
  exit 0
fi

find_java() {
  if [ -n "${JAVA_HOME:-}" ] && [ -x "$JAVA_HOME/bin/java" ]; then
    printf '%s' "$JAVA_HOME/bin/java"
  elif command -v java >/dev/null 2>&1; then
    command -v java
  else
    die "Java 17 or newer is required, but 'java' was not found on PATH (and JAVA_HOME is not set)."
  fi
}

check_java_version() {
  local java_bin version_line raw_ver major
  java_bin="$(find_java)"
  version_line="$("$java_bin" -version 2>&1 | head -n 1 || true)"
  raw_ver="$(printf '%s' "$version_line" | sed -nE 's/.*"([0-9]+)(\.[0-9]+)?.*".*/\1/p')"
  if [ -z "$raw_ver" ]; then
    die "Unable to determine Java version from: $version_line"
  fi
  major="$raw_ver"
  if [ "$major" -lt 17 ]; then
    die "Java 17 or newer is required (found Java $major from $java_bin)."
  fi
}

compute_sha256() {
  local file="$1"
  if command -v sha256sum >/dev/null 2>&1; then
    sha256sum "$file" | awk '{print $1}'
  elif command -v shasum >/dev/null 2>&1; then
    shasum -a 256 "$file" | awk '{print $1}'
  else
    die "Neither 'sha256sum' nor 'shasum' is available to verify artifact integrity."
  fi
}

posix_quote() {
  local s="$1" escaped
  escaped="$(printf '%s' "$s" | sed "s/'/'\\\\''/g")"
  printf "'%s'" "$escaped"
}

resolve_latest_version() {
  command -v curl >/dev/null 2>&1 || die "'curl' is required to download jasypt-cli."
  local api_url tag
  api_url="https://api.github.com/repos/${REPO}/releases/latest"
  tag="$(curl -fsSL "$api_url" | sed -nE 's/.*"tag_name"[[:space:]]*:[[:space:]]*"([^"]+)".*/\1/p' | head -n 1)"
  [ -n "$tag" ] || die "Unable to determine latest release tag from $api_url. Pass --version <ver> explicitly."
  tag="${tag#jasypt-spring-boot-parent-}"
  tag="${tag#v}"
  printf '%s' "$tag"
}

normalize_version() {
  local v="$1"
  v="${v#jasypt-spring-boot-parent-}"
  v="${v#v}"
  printf '%s' "$v"
}

check_java_version
JAVA_BIN="$(find_java)"

if [ -n "$VERSION" ]; then
  VERSION="$(normalize_version "$VERSION")"
elif [ -n "$FROM_DIR" ]; then
  jar_match="$(find "$FROM_DIR" -maxdepth 1 -type f -name 'jasypt-cli-*-exec.jar' | head -n 1 || true)"
  [ -n "$jar_match" ] || die "No jasypt-cli-*-exec.jar found in $FROM_DIR"
  base_name="$(basename "$jar_match")"
  VERSION="${base_name#jasypt-cli-}"
  VERSION="${VERSION%-exec.jar}"
else
  VERSION="$(resolve_latest_version)"
fi

[[ "$VERSION" =~ ^[0-9A-Za-z._-]+$ ]] || die "Invalid version format: '$VERSION'"

JAR_NAME="jasypt-cli-${VERSION}-exec.jar"
SHA_NAME="${JAR_NAME}.sha256"

TMP_DIR="$(mktemp -d)"
cleanup() {
  rm -rf "$TMP_DIR"
}
trap cleanup EXIT

if [ -n "$FROM_DIR" ]; then
  [ -f "$FROM_DIR/$JAR_NAME" ] || die "Missing JAR in local directory: $FROM_DIR/$JAR_NAME"
  [ -f "$FROM_DIR/$SHA_NAME" ] || die "Missing checksum file in local directory: $FROM_DIR/$SHA_NAME"
  cp "$FROM_DIR/$JAR_NAME" "$TMP_DIR/$JAR_NAME"
  cp "$FROM_DIR/$SHA_NAME" "$TMP_DIR/$SHA_NAME"
else
  command -v curl >/dev/null 2>&1 || die "'curl' is required to download jasypt-cli."
  TAG="jasypt-spring-boot-parent-${VERSION}"
  GH_BASE="https://github.com/${REPO}/releases/download/${TAG}"
  MC_BASE="https://repo1.maven.org/maven2/com/github/ulisesbocchio/jasypt-cli/${VERSION}"

  log "Downloading ${JAR_NAME} (${VERSION})..."
  if curl -fsSL "${GH_BASE}/${JAR_NAME}" -o "$TMP_DIR/$JAR_NAME" \
    && curl -fsSL "${GH_BASE}/${SHA_NAME}" -o "$TMP_DIR/$SHA_NAME"; then
    log "Fetched artifact and SHA-256 checksum from GitHub Releases."
  elif curl -fsSL "${MC_BASE}/${JAR_NAME}" -o "$TMP_DIR/$JAR_NAME" \
    && curl -fsSL "${MC_BASE}/${SHA_NAME}" -o "$TMP_DIR/$SHA_NAME"; then
    log "Fetched artifact and SHA-256 checksum from Maven Central."
  else
    die "Failed to download ${JAR_NAME} and ${SHA_NAME} from GitHub Releases or Maven Central."
  fi
fi

expected_sha="$(awk '{print $1; exit}' "$TMP_DIR/$SHA_NAME" | tr '[:upper:]' '[:lower:]')"
[[ "$expected_sha" =~ ^[0-9a-f]{64}$ ]] || die "Invalid SHA-256 checksum format in $SHA_NAME."

actual_sha="$(compute_sha256 "$TMP_DIR/$JAR_NAME" | tr '[:upper:]' '[:lower:]')"
if [ "$actual_sha" != "$expected_sha" ]; then
  die "SHA-256 checksum mismatch for ${JAR_NAME}! Expected ${expected_sha}, got ${actual_sha}."
fi
log "Verified SHA-256 checksum: ${actual_sha}"

# Validate the staged JAR BEFORE replacing any installed files so a broken artifact
# cannot clobber an existing working installation.
if smoke_out="$("$JAVA_BIN" -jar "$TMP_DIR/$JAR_NAME" --version 2>/dev/null)"; then
  SMOKE_MSG="$smoke_out"
elif "$JAVA_BIN" -jar "$TMP_DIR/$JAR_NAME" --help >/dev/null 2>&1; then
  SMOKE_MSG="jasypt --help succeeded"
else
  die "Staged JAR ${JAR_NAME} failed validation; existing installation was not modified."
fi

mkdir -p "$DATA_DIR" "$BIN_DIR"
DATA_DIR="$(CDPATH='' cd -- "$DATA_DIR" && pwd)"
BIN_DIR="$(CDPATH='' cd -- "$BIN_DIR" && pwd)"

TARGET_JAR="$DATA_DIR/$JAR_NAME"
[ ! -d "$TARGET_JAR" ] || die "Destination JAR path is an existing directory: $TARGET_JAR"
[ ! -d "$BIN_DIR/jasypt" ] || die "Destination launcher path is an existing directory: $BIN_DIR/jasypt"
QUOTED_TARGET_JAR="$(posix_quote "$TARGET_JAR")"

LAUNCHER_TMP="$TMP_DIR/jasypt"
cat > "$LAUNCHER_TMP" <<EOF
#!/usr/bin/env sh
set -eu
if [ -n "\${JAVA_HOME:-}" ] && [ -x "\$JAVA_HOME/bin/java" ]; then
  JAVA_CMD="\$JAVA_HOME/bin/java"
else
  JAVA_CMD="java"
fi
exec "\$JAVA_CMD" -jar ${QUOTED_TARGET_JAR} "\$@"
EOF
chmod 0755 "$LAUNCHER_TMP"

mv "$TMP_DIR/$JAR_NAME" "$TARGET_JAR"
chmod 0644 "$TARGET_JAR"
mv "$LAUNCHER_TMP" "$BIN_DIR/jasypt"

MANIFEST_FILE="$DATA_DIR/$MANIFEST_NAME"
if [ ! -f "$MANIFEST_FILE" ] || ! grep -qxF "$JAR_NAME" "$MANIFEST_FILE"; then
  printf '%s\n' "$JAR_NAME" >> "$MANIFEST_FILE"
fi

log "Installed jasypt ${VERSION}:"
log "  Binary : $BIN_DIR/jasypt"
log "  JAR    : $TARGET_JAR"
log "Smoke check: ${SMOKE_MSG}"

case ":${PATH:-}:" in
  *":$BIN_DIR:"*)
    ;;
  *)
    log ""
    log "Note: $BIN_DIR is not on your PATH. Add it to your shell profile:"
    log "  export PATH=\"$BIN_DIR:\$PATH\""
    ;;
esac
