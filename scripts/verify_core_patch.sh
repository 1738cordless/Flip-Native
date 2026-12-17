#!/usr/bin/env bash
# Verify Flip Native's local core patch before building/releasing.
#
# Checks:
#   1. The committed patch applies cleanly to the pristine, pinned core
#      submodule commit (using a temporary git index, so it does not matter
#      whether the working submodule is clean, dirty, or has CRLF endings).
#   2. The patched files still contain the required Static Core integration
#      hooks (guards against a truncated or stale patch silently dropping
#      local core modifications).
#   3. In a developer checkout, the submodule's local modifications match the
#      committed patch exactly (guards against forgetting to regenerate it).
#
# Usage: bash scripts/verify_core_patch.sh [path/to/patch]
set -euo pipefail

repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$repo_root"

submodule_rel="android/app/src/main/cpp/third_party/melonDS"
default_patch_rel="android/app/src/main/cpp/patches/melonDS-flipnative.patch"
patch_arg="${1:-$default_patch_rel}"

fail() {
  echo "verify_core_patch: ERROR: $*" >&2
  exit 1
}

# Native git on Windows does not accept MSYS-style /d/... paths.
native_path() {
  if command -v cygpath >/dev/null 2>&1; then
    case "$1" in
      /*) cygpath -m "$1" ;;
      *) printf '%s\n' "$1" ;;
    esac
  else
    printf '%s\n' "$1"
  fi
}

resolve_path() {
  case "$1" in
    /*|[A-Za-z]:/*) native_path "$1" ;;
    *) native_path "$repo_root/$1" ;;
  esac
}

[ -d "$submodule_rel" ] || fail "core submodule missing at $submodule_rel (run: git submodule update --init --recursive)"
[ -f "$patch_arg" ] || fail "core patch missing: $patch_arg (regenerate it from the submodule diff and commit it)"
patch_file="$(resolve_path "$patch_arg")"
[ -s "$patch_file" ] || fail "core patch is empty: $patch_arg"
grep -q '^diff --git ' "$patch_file" || fail "core patch does not look like a git diff: $patch_arg"

pinned="$(git ls-tree HEAD -- "$submodule_rel" | awk '{print $3}')"
[ -n "$pinned" ] || fail "could not read pinned core submodule commit from HEAD"
if ! git -C "$submodule_rel" cat-file -e "${pinned}^{commit}" 2>/dev/null; then
  fail "pinned core commit ${pinned:0:12} is unavailable in $submodule_rel (run: git submodule update --init --recursive)"
fi

git_dir="$(git -C "$submodule_rel" rev-parse --absolute-git-dir)"
tmp_index="${git_dir}/flip-verify-patch-index.$$"
tmp_arm="${git_dir}/flip-verify-ARM.$$"
tmp_mem="${git_dir}/flip-verify-ARMJIT_Memory.$$"
tmp_jit_h="${git_dir}/flip-verify-ARMJIT.h.$$"
tmp_jit="${git_dir}/flip-verify-ARMJIT.cpp.$$"
tmp_mem_h="${git_dir}/flip-verify-ARMJIT_Memory.h.$$"
tmp_local="${git_dir}/flip-verify-local-diff.$$"
cleanup() {
  rm -f "$tmp_index" "$tmp_index.lock" "$tmp_arm" "$tmp_mem" "$tmp_jit_h" "$tmp_jit" "$tmp_mem_h" "$tmp_local" 2>/dev/null || true
}
trap cleanup EXIT

# --- 1. Patch applies cleanly to the pristine pinned core tree ---------------
rm -f "$tmp_index"
GIT_INDEX_FILE="$tmp_index" git -C "$submodule_rel" read-tree "$pinned" \
  || fail "failed to read pinned core tree ${pinned:0:12} into a temporary index"

if ! GIT_INDEX_FILE="$tmp_index" git -C "$submodule_rel" apply --cached --check "$patch_file"; then
  fail "core patch does NOT apply cleanly to pinned core commit ${pinned:0:12}: $patch_arg
Regenerate it from the submodule diff (see docs/FLIP_NATIVE_DEV_CONTEXT.md) and commit the patch file."
fi

# --- 2. Patched result contains the required integration hooks ---------------
GIT_INDEX_FILE="$tmp_index" git -C "$submodule_rel" apply --cached "$patch_file" \
  || fail "core patch failed to apply after --check succeeded"

GIT_INDEX_FILE="$tmp_index" git -C "$submodule_rel" show :src/ARM.cpp > "$tmp_arm" \
  || fail "patched tree is missing src/ARM.cpp"
GIT_INDEX_FILE="$tmp_index" git -C "$submodule_rel" show :src/ARMJIT_Memory.cpp > "$tmp_mem" \
  || fail "patched tree is missing src/ARMJIT_Memory.cpp"
GIT_INDEX_FILE="$tmp_index" git -C "$submodule_rel" show :src/ARMJIT.h > "$tmp_jit_h" \
  || fail "patched tree is missing src/ARMJIT.h"
GIT_INDEX_FILE="$tmp_index" git -C "$submodule_rel" show :src/ARMJIT.cpp > "$tmp_jit" \
  || fail "patched tree is missing src/ARMJIT.cpp"
GIT_INDEX_FILE="$tmp_index" git -C "$submodule_rel" show :src/ARMJIT_Memory.h > "$tmp_mem_h" \
  || fail "patched tree is missing src/ARMJIT_Memory.h"

grep -q 'StaticAotRuntime.h' "$tmp_arm" \
  || fail "patched src/ARM.cpp is missing the StaticAotRuntime.h include"
grep -q 'TryRunStaticBlock' "$tmp_arm" \
  || fail "patched src/ARM.cpp is missing the TryRunStaticBlock integration"
grep -q 'fastmemMapped' "$tmp_mem" \
  || fail "patched src/ARMJIT_Memory.cpp is missing the Android fastmem mapping fix"
grep -q 'StaticAotHooks.h' "$tmp_jit_h" \
  || fail "patched src/ARMJIT.h is missing the StaticAotHooks.h include"
grep -q 'NotifyCodeWrite' "$tmp_jit_h" \
  || fail "patched src/ARMJIT.h is missing the CheckAndInvalidate code-write hook (SMC invalidation)"
grep -q 'ReconcileCodeProtection' "$tmp_jit_h" \
  || fail "patched src/ARMJIT.h is missing the ReconcileCodeProtection declaration"
grep -q 'NotifyJitInvalidateByAddr' "$tmp_jit" \
  || fail "patched src/ARMJIT.cpp is missing the InvalidateByAddr hook"
grep -q 'NotifyJitCacheReset' "$tmp_jit" \
  || fail "patched src/ARMJIT.cpp is missing the ResetBlockCache hook"
grep -q 'NotifyJitInvalidateRegion' "$tmp_jit" \
  || fail "patched src/ARMJIT.cpp is missing the ITCM/WVRAM bulk invalidation hooks"
grep -q 'IsCodePagePinned' "$tmp_jit" \
  || fail "patched src/ARMJIT.cpp is missing the static code-page pin checks"
grep -q 'ReconcileCodeProtection' "$tmp_jit" \
  || fail "patched src/ARMJIT.cpp is missing the ReconcileCodeProtection implementation"
grep -q 'IsPageProtected' "$tmp_mem_h" \
  || fail "patched src/ARMJIT_Memory.h is missing the IsPageProtected query"
grep -q 'IsCodePagePinned' "$tmp_mem" \
  || fail "patched src/ARMJIT_Memory.cpp is missing the MapAtAddress static code-page pin check"
grep -q 'IsPageProtected' "$tmp_mem" \
  || fail "patched src/ARMJIT_Memory.cpp is missing the IsPageProtected implementation"

echo "OK: core patch applies cleanly to pinned submodule commit ${pinned:0:12}"

# --- 3. Local dirty submodule state matches the committed patch -------------
sub_head="$(git -C "$submodule_rel" rev-parse HEAD)"
if [ "$sub_head" != "$pinned" ]; then
  fail "submodule HEAD ${sub_head:0:12} does not match pinned commit ${pinned:0:12} (run: git submodule update --init --recursive)"
fi

dirty="$(git -C "$submodule_rel" status --porcelain --untracked-files=no)"
if [ -n "$dirty" ]; then
  git -C "$submodule_rel" diff HEAD --no-color > "$tmp_local" \
    || fail "could not read local submodule diff"
  if ! cmp -s "$patch_file" "$tmp_local"; then
    fail "local submodule modifications do not match $patch_arg
Regenerate the committed patch before pushing:
  git -C $submodule_rel diff HEAD --no-color > $default_patch_rel"
  fi
  echo "OK: local submodule modifications match committed core patch"
fi
