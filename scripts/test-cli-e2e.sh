#!/usr/bin/env bash
set -euo pipefail

# End-to-end verification of:
#   1. ShellCheck linting on scripts/install.sh and scripts/test-cli-e2e.sh
#   2. SHA-256 tamper rejection in scripts/install.sh
#   3. Non-root installation & smoke test via scripts/install.sh
#   4. Real CLI round-trips across all 4 documented encryption flavors:
#      - AES-256-GCM (256-bit key file + inline key + YAML file encrypt/decrypt)
#      - AES-256-GCM (password mode: --gcm-secret-key-password-env and --password-env + --algorithm AES-256-GCM)
#      - Asymmetric RSA (PEM hardened OAEP-SHA256 + authenticated hybrid v2, plus DER)
#      - PBE Password (value + file + reencrypt rotation)
#   5. Clean uninstall via scripts/install.sh --uninstall
#   6. Optional Homebrew formula install + brew test + uninstall (--homebrew, macOS)

ROOT_DIR="$(cd "$(dirname "$0")/.." && pwd)"
RUN_HOMEBREW=false

while [ "$#" -gt 0 ]; do
  case "$1" in
    --homebrew)
      RUN_HOMEBREW=true
      shift
      ;;
    *)
      printf 'Unknown option: %s\n' "$1" >&2
      exit 1
      ;;
  esac
done

compute_sha256() {
  if command -v sha256sum >/dev/null 2>&1; then
    sha256sum "$1" | awk '{print $1}'
  else
    shasum -a 256 "$1" | awk '{print $1}'
  fi
}

assert_eq() {
  local expected="$1" actual="$2" label="$3"
  if [ "$expected" != "$actual" ]; then
    printf 'FAIL [%s]: expected "%s", got "%s"\n' "$label" "$expected" "$actual" >&2
    exit 1
  fi
  printf 'PASS [%s]\n' "$label"
}

if command -v shellcheck >/dev/null 2>&1; then
  shellcheck "$ROOT_DIR/scripts/install.sh" "$ROOT_DIR/scripts/test-cli-e2e.sh"
  printf 'PASS [shellcheck]\n'
else
  printf 'SKIP [shellcheck not installed]\n'
fi

JAR_PATH="$(find "$ROOT_DIR/jasypt-cli/target" -maxdepth 1 -type f -name 'jasypt-cli-*-exec.jar' | head -n 1 || true)"
if [ -z "$JAR_PATH" ]; then
  printf 'Error: jasypt-cli-*-exec.jar not found under %s/jasypt-cli/target. Run mvn -pl jasypt-cli -am package first.\n' "$ROOT_DIR" >&2
  exit 1
fi
JAR_NAME="$(basename "$JAR_PATH")"
VERSION="${JAR_NAME#jasypt-cli-}"
VERSION="${VERSION%-exec.jar}"
JAR_SHA="$(compute_sha256 "$JAR_PATH")"

WORK_DIR="$(mktemp -d)"
BREW_TAP_NAME="local/jasypt-e2e-$$"
BREW_INSTALLED=false
BREW_TAPPED=false
cleanup() {
  if [ "$BREW_INSTALLED" = true ]; then
    HOMEBREW_NO_AUTO_UPDATE=1 brew uninstall --force "${BREW_TAP_NAME}/jasypt" >/dev/null 2>&1 || true
  fi
  if [ "$BREW_TAPPED" = true ]; then
    HOMEBREW_NO_AUTO_UPDATE=1 brew untap --force "$BREW_TAP_NAME" >/dev/null 2>&1 || true
  fi
  rm -rf "$WORK_DIR"
}
trap cleanup EXIT

# Stage release artifacts + valid & tampered checksum dirs
STAGE_OK="$WORK_DIR/stage-ok"
STAGE_BAD="$WORK_DIR/stage-bad"
mkdir -p "$STAGE_OK" "$STAGE_BAD"
cp "$JAR_PATH" "$STAGE_OK/$JAR_NAME"
printf '%s  %s\n' "$JAR_SHA" "$JAR_NAME" > "$STAGE_OK/${JAR_NAME}.sha256"

cp "$JAR_PATH" "$STAGE_BAD/$JAR_NAME"
printf '0000000000000000000000000000000000000000000000000000000000000000  %s\n' "$JAR_NAME" > "$STAGE_BAD/${JAR_NAME}.sha256"

# 1. Tamper detection (explicitly sandboxed --bin-dir / --data-dir)
BAD_BIN="$WORK_DIR/bad-bin"
BAD_DATA="$WORK_DIR/bad-data"
mkdir -p "$BAD_BIN" "$BAD_DATA"
if bash "$ROOT_DIR/scripts/install.sh" --version "$VERSION" --from-dir "$STAGE_BAD" --bin-dir "$BAD_BIN" --data-dir "$BAD_DATA" >/dev/null 2>&1; then
  printf 'FAIL [tampered checksum should have failed]\n' >&2
  exit 1
fi
if [ -e "$BAD_BIN/jasypt" ]; then
  printf 'FAIL [tampered install left launcher behind]\n' >&2
  exit 1
fi
printf 'PASS [install.sh rejects tampered SHA-256 checksum]\n'

# 2. Non-root happy-path install (with apostrophe + space in data dir and unrelated sibling file)
TEST_BIN="$WORK_DIR/bin dir"
TEST_DATA="$WORK_DIR/O'Brien data"
mkdir -p "$TEST_BIN" "$TEST_DATA"
printf 'keep-me\n' > "$TEST_DATA/unrelated.txt"
bash "$ROOT_DIR/scripts/install.sh" --version "$VERSION" --from-dir "$STAGE_OK" --bin-dir "$TEST_BIN" --data-dir "$TEST_DATA"
JASYPT="$TEST_BIN/jasypt"
[ -x "$JASYPT" ] || { printf 'FAIL [jasypt launcher not executable]\n' >&2; exit 1; }

VER_OUT="$(cd /tmp && "$JASYPT" --version)"
assert_eq "jasypt $VERSION" "$VER_OUT" "jasypt --version"
"$JASYPT" --help >/dev/null
printf 'PASS [jasypt --help]\n'

# 3A. Flavor 1: AES-256-GCM with 256-bit key (file + inline + YAML file)
GCM_DIR="$WORK_DIR/gcm-key"
mkdir -p "$GCM_DIR"
openssl rand -base64 32 > "$GCM_DIR/secret_key.b64"
GCM_KEY_STR="$(tr -d '\r\n' < "$GCM_DIR/secret_key.b64")"

ENC_GCM_KEY="$("$JASYPT" encrypt-value \
  --gcm-secret-key-location "file:$GCM_DIR/secret_key.b64" \
  --value "db-gcm-key-secret")"
DEC_GCM_KEY="$("$JASYPT" decrypt-value \
  --gcm-secret-key-string "$GCM_KEY_STR" \
  --value "$ENC_GCM_KEY")"
assert_eq "db-gcm-key-secret" "$DEC_GCM_KEY" "AES-256-GCM 256-bit key round-trip"

cat > "$GCM_DIR/application.yml" <<'YAML'
app:
  secret: DEC(yaml-gcm-secret)
YAML
"$JASYPT" encrypt \
  --file "$GCM_DIR/application.yml" \
  --gcm-secret-key-location "file:$GCM_DIR/secret_key.b64"
grep -q 'ENC(' "$GCM_DIR/application.yml" || { printf 'FAIL [GCM YAML encrypt did not write ENC(...)]\n' >&2; exit 1; }
DEC_GCM_YAML="$("$JASYPT" decrypt \
  --file "$GCM_DIR/application.yml" \
  --gcm-secret-key-location "file:$GCM_DIR/secret_key.b64")"
grep -q 'DEC(yaml-gcm-secret)' <<< "$DEC_GCM_YAML" || { printf 'FAIL [GCM YAML decrypt mismatch]\n' >&2; exit 1; }
printf 'PASS [AES-256-GCM YAML file encrypt/decrypt]\n'

# 3B. Flavor 2: AES-256-GCM with password (both gcm-secret-key-password and 6.2+ password + AES-256-GCM)
ENC_GCM_PASS="$(JASYPT_GCM_PASSWORD="gcm-pass-e2e" "$JASYPT" encrypt-value \
  --gcm-secret-key-password-env JASYPT_GCM_PASSWORD \
  --value "gcm-password-secret")"
DEC_GCM_PASS="$(JASYPT_GCM_PASSWORD="gcm-pass-e2e" "$JASYPT" decrypt-value \
  --gcm-secret-key-password-env JASYPT_GCM_PASSWORD \
  --value "$ENC_GCM_PASS")"
assert_eq "gcm-password-secret" "$DEC_GCM_PASS" "AES-256-GCM gcm-secret-key-password round-trip"

ENC_OPTIN_GCM="$(JASYPT_ENCRYPTOR_PASSWORD="optin-pass-e2e" "$JASYPT" encrypt-value \
  --password-env JASYPT_ENCRYPTOR_PASSWORD \
  --algorithm AES-256-GCM \
  --value "optin-gcm-secret")"
DEC_OPTIN_GCM="$(JASYPT_ENCRYPTOR_PASSWORD="optin-pass-e2e" "$JASYPT" decrypt-value \
  --password-env JASYPT_ENCRYPTOR_PASSWORD \
  --algorithm AES-256-GCM \
  --value "$ENC_OPTIN_GCM")"
assert_eq "optin-gcm-secret" "$DEC_OPTIN_GCM" "AES-256-GCM opt-in password mode round-trip"

# 3C. Flavor 3: Asymmetric RSA (PEM hardened OAEP-SHA256 + authenticated hybrid v2, and DER)
RSA_DIR="$WORK_DIR/rsa"
mkdir -p "$RSA_DIR"
openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out "$RSA_DIR/private_key.pem" >/dev/null 2>&1
openssl pkey -in "$RSA_DIR/private_key.pem" -pubout -out "$RSA_DIR/public_key.pem" >/dev/null 2>&1
openssl pkcs8 -topk8 -inform PEM -outform DER -in "$RSA_DIR/private_key.pem" -out "$RSA_DIR/private_key.der" -nocrypt >/dev/null 2>&1
openssl pkey -pubin -in "$RSA_DIR/public_key.pem" -outform DER -out "$RSA_DIR/public_key.der" >/dev/null 2>&1

ENC_RSA_PEM="$("$JASYPT" encrypt-value \
  --public-key-location "file:$RSA_DIR/public_key.pem" \
  --public-key-format PEM \
  --asymmetric-algorithm RSA/ECB/OAEPWithSHA-256AndMGF1Padding \
  --asymmetric-hybrid true \
  --asymmetric-hybrid-authenticated true \
  --value "rsa-pem-hybrid-secret")"
DEC_RSA_PEM="$("$JASYPT" decrypt-value \
  --private-key-location "file:$RSA_DIR/private_key.pem" \
  --private-key-format PEM \
  --asymmetric-algorithm RSA/ECB/OAEPWithSHA-256AndMGF1Padding \
  --asymmetric-hybrid true \
  --asymmetric-strict-hybrid true \
  --asymmetric-hybrid-authenticated true \
  --asymmetric-min-key-bits 2048 \
  --value "$ENC_RSA_PEM")"
assert_eq "rsa-pem-hybrid-secret" "$DEC_RSA_PEM" "Asymmetric RSA PEM hardened hybrid round-trip"

ENC_RSA_DER="$("$JASYPT" encrypt-value \
  --public-key-location "file:$RSA_DIR/public_key.der" \
  --public-key-format DER \
  --value "rsa-der-secret")"
DEC_RSA_DER="$("$JASYPT" decrypt-value \
  --private-key-location "file:$RSA_DIR/private_key.der" \
  --private-key-format DER \
  --value "$ENC_RSA_DER")"
assert_eq "rsa-der-secret" "$DEC_RSA_DER" "Asymmetric RSA DER round-trip"

# 3D. Flavor 4: PBE Password (value + file + reencrypt rotation)
PBE_DIR="$WORK_DIR/pbe"
mkdir -p "$PBE_DIR"
ENC_PBE="$(JASYPT_ENCRYPTOR_PASSWORD="pbe-old-pass" "$JASYPT" encrypt-value \
  --password-env JASYPT_ENCRYPTOR_PASSWORD \
  --value "pbe-secret")"
DEC_PBE="$(JASYPT_ENCRYPTOR_PASSWORD="pbe-old-pass" "$JASYPT" decrypt-value \
  --password-env JASYPT_ENCRYPTOR_PASSWORD \
  --value "$ENC_PBE")"
assert_eq "pbe-secret" "$DEC_PBE" "PBE password round-trip"

printf 'db.password=DEC(rotated-secret)\n' > "$PBE_DIR/application.properties"
JASYPT_ENCRYPTOR_PASSWORD="pbe-old-pass" "$JASYPT" encrypt \
  --file "$PBE_DIR/application.properties" \
  --password-env JASYPT_ENCRYPTOR_PASSWORD
OLD_PASS="pbe-old-pass" NEW_PASS="pbe-new-pass" "$JASYPT" reencrypt \
  --file "$PBE_DIR/application.properties" \
  --old-password-env OLD_PASS \
  --password-env NEW_PASS
DEC_ROTATED="$(JASYPT_ENCRYPTOR_PASSWORD="pbe-new-pass" "$JASYPT" decrypt \
  --file "$PBE_DIR/application.properties" \
  --password-env JASYPT_ENCRYPTOR_PASSWORD)"
assert_eq "db.password=DEC(rotated-secret)" "$(printf '%s' "$DEC_ROTATED" | tr -d '\r\n')" "PBE reencrypt rotation"

# 3E. 7.1.0 Secret-safe stdin/file inputs & zero-key inspect + CycloneDX 1.6 CBOM
printf '%s\n' 'stdin-pass-e2e' > "$WORK_DIR/pw.txt"
ENC_STDIN="$(printf '%s' 'stdin-value-secret' | "$JASYPT" encrypt-value \
  --password-file "$WORK_DIR/pw.txt" \
  --value-stdin)"
DEC_STDIN="$(printf '%s\n' 'stdin-pass-e2e' | SECRET_TOKEN="$ENC_STDIN" "$JASYPT" decrypt-value \
  --password-stdin \
  --value-env SECRET_TOKEN)"
assert_eq "stdin-value-secret" "$DEC_STDIN" "Secret-safe --password-file/--value-stdin/--password-stdin/--value-env round-trip"

INSPECT_DIR="$WORK_DIR/inspect-test"
mkdir -p "$INSPECT_DIR"
printf 'db.password=%s\napi.token=%s\n' "$ENC_STDIN" "$ENC_RSA_PEM" > "$INSPECT_DIR/application.properties"
CBOM_OUT="$("$JASYPT" inspect --dir "$INSPECT_DIR" --format cbom)"
grep -q '"bomFormat": "CycloneDX"' <<< "$CBOM_OUT" || { printf 'FAIL [inspect CBOM missing bomFormat]\n' >&2; exit 1; }
grep -q '"specVersion": "1.6"' <<< "$CBOM_OUT" || { printf 'FAIL [inspect CBOM missing specVersion 1.6]\n' >&2; exit 1; }
grep -q 'JSB_V2_AES_256_GCM' <<< "$CBOM_OUT" || { printf 'FAIL [inspect CBOM missing JSB_V2_AES_256_GCM]\n' >&2; exit 1; }
grep -q 'ASYMMETRIC_HYBRID_V2' <<< "$CBOM_OUT" || { printf 'FAIL [inspect CBOM missing ASYMMETRIC_HYBRID_V2]\n' >&2; exit 1; }
set +e
"$JASYPT" inspect --file "$INSPECT_DIR/application.properties" --fail-on quantum-vulnerable >/dev/null 2>&1
INSPECT_RC=$?
set -e
assert_eq "3" "$INSPECT_RC" "jasypt inspect --fail-on quantum-vulnerable exits with code 3"
printf 'PASS [jasypt inspect zero-key CBOM & --fail-on gate]\n'

# 3F. 7.2.0 JSB3 suites: keygen, XAES-256-GCM + key-id, Argon2id, wrap-dek & CBOM
JSB3_DIR="$WORK_DIR/jsb3-test"
mkdir -p "$JSB3_DIR"
"$JASYPT" keygen --suite xaes-256-gcm --out "$JSB3_DIR/xaes.key" >/dev/null
[ -f "$JSB3_DIR/xaes.key" ] || { printf 'FAIL [jasypt keygen did not write key file]\n' >&2; exit 1; }

ENC_XAES="$("$JASYPT" encrypt-value \
  --suite xaes-256-gcm \
  --key-id 2026-q1 \
  --gcm-secret-key-location "file:$JSB3_DIR/xaes.key" \
  --value "xaes-e2e-secret")"
DEC_XAES="$("$JASYPT" decrypt-value \
  --suite xaes-256-gcm \
  --gcm-secret-key-location "file:$JSB3_DIR/xaes.key" \
  --value "$ENC_XAES")"
assert_eq "xaes-e2e-secret" "$DEC_XAES" "JSB3 XAES-256-GCM + key-id round-trip"

ENC_ARGON2="$(JASYPT_ENCRYPTOR_PASSWORD="argon2-pass-e2e" "$JASYPT" encrypt-value \
  --suite argon2id-xaes-256-gcm \
  --key-id pw-v1 \
  --argon2-memory-kib 1024 \
  --argon2-iterations 1 \
  --argon2-parallelism 1 \
  --password-env JASYPT_ENCRYPTOR_PASSWORD \
  --value "argon2-e2e-secret")"
DEC_ARGON2="$(JASYPT_ENCRYPTOR_PASSWORD="argon2-pass-e2e" "$JASYPT" decrypt-value \
  --suite argon2id-xaes-256-gcm \
  --password-env JASYPT_ENCRYPTOR_PASSWORD \
  --value "$ENC_ARGON2")"
assert_eq "argon2-e2e-secret" "$DEC_ARGON2" "JSB3 Argon2id + XAES-256-GCM round-trip"

WRAPPED_DEK="$("$JASYPT" wrap-dek \
  --suite xaes-256-gcm \
  --key-id kek-1 \
  --gcm-secret-key-location "file:$JSB3_DIR/xaes.key")"
ENC_DEK="$("$JASYPT" encrypt-value \
  --suite xaes-256-gcm \
  --gcm-secret-key-location "file:$JSB3_DIR/xaes.key" \
  --wrapped-dek "$WRAPPED_DEK" \
  --value "wrapped-dek-e2e-secret")"
DEC_DEK="$("$JASYPT" decrypt-value \
  --suite xaes-256-gcm \
  --gcm-secret-key-location "file:$JSB3_DIR/xaes.key" \
  --wrapped-dek "$WRAPPED_DEK" \
  --value "$ENC_DEK")"
assert_eq "wrapped-dek-e2e-secret" "$DEC_DEK" "JSB3 two-tier wrap-dek round-trip"

printf 'xaes.secret=%s\nargon2.secret=%s\n' "$ENC_XAES" "$ENC_ARGON2" > "$JSB3_DIR/application.properties"
CBOM_JSB3="$("$JASYPT" inspect --file "$JSB3_DIR/application.properties" --format cbom)"
grep -q 'JSB_V3_XAES_256_GCM' <<< "$CBOM_JSB3" || { printf 'FAIL [inspect CBOM missing JSB_V3_XAES_256_GCM]\n' >&2; exit 1; }
grep -q 'JSB_V3_ARGON2ID_XAES_256_GCM' <<< "$CBOM_JSB3" || { printf 'FAIL [inspect CBOM missing JSB_V3_ARGON2ID_XAES_256_GCM]\n' >&2; exit 1; }
"$JASYPT" inspect --file "$JSB3_DIR/application.properties" --fail-on legacy,quantum-vulnerable >/dev/null
printf 'PASS [JSB3 keygen, XAES-256-GCM, Argon2id, wrap-dek & CycloneDX CBOM]\n'

# 4. Uninstall (verifies launcher & JAR removed while unrelated user file is preserved)
bash "$ROOT_DIR/scripts/install.sh" --uninstall --bin-dir "$TEST_BIN" --data-dir "$TEST_DATA"
if [ -e "$TEST_BIN/jasypt" ] || [ -e "$TEST_DATA/$JAR_NAME" ]; then
  printf 'FAIL [uninstall left installer files behind]\n' >&2
  exit 1
fi
if [ ! -f "$TEST_DATA/unrelated.txt" ]; then
  printf 'FAIL [uninstall deleted unrelated user file]\n' >&2
  exit 1
fi
printf 'PASS [install.sh --uninstall preserves unrelated files]\n'

# 5. Optional Homebrew formula E2E (macOS)
if [ "$RUN_HOMEBREW" = true ]; then
  command -v brew >/dev/null 2>&1 || { printf 'Error: brew not found for --homebrew test\n' >&2; exit 1; }
  HOMEBREW_NO_AUTO_UPDATE=1 NONINTERACTIVE=1 HOMEBREW_DEVELOPER=1 brew tap-new --no-git "$BREW_TAP_NAME" </dev/null >/dev/null
  BREW_TAPPED=true
  TAP_REPO="$(brew --repository "$BREW_TAP_NAME")"
  mkdir -p "$TAP_REPO/Formula"
  JAR_URL="file://${STAGE_OK}/${JAR_NAME}"
  sed \
    -e "s|{{URL}}|${JAR_URL}|g" \
    -e "s|{{VERSION}}|${VERSION}|g" \
    -e "s|{{SHA256}}|${JAR_SHA}|g" \
    "$ROOT_DIR/packaging/homebrew/jasypt.rb.tmpl" > "$TAP_REPO/Formula/jasypt.rb"

  HOMEBREW_NO_AUTO_UPDATE=1 NONINTERACTIVE=1 brew trust --tap "$BREW_TAP_NAME" </dev/null >/dev/null 2>&1 || true
  HOMEBREW_NO_AUTO_UPDATE=1 NONINTERACTIVE=1 brew install "${BREW_TAP_NAME}/jasypt" </dev/null
  BREW_INSTALLED=true
  HOMEBREW_NO_AUTO_UPDATE=1 NONINTERACTIVE=1 brew test "${BREW_TAP_NAME}/jasypt" </dev/null
  HOMEBREW_NO_AUTO_UPDATE=1 NONINTERACTIVE=1 brew uninstall "${BREW_TAP_NAME}/jasypt" </dev/null
  BREW_INSTALLED=false
  HOMEBREW_NO_AUTO_UPDATE=1 NONINTERACTIVE=1 brew untap "$BREW_TAP_NAME" </dev/null
  BREW_TAPPED=false
  printf 'PASS [Homebrew formula install + brew test + uninstall]\n'
fi

printf '\nALL CLI E2E CHECKS PASSED!\n'
