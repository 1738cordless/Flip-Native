#!/usr/bin/env bash
# Verify Flip Native's minimal Android fastmem core patch before building/releasing.
#
# Checks:
#   1. The committed patch applies cleanly to the pristine, pinned core
#      submodule commit (using a temporary git index).
#   2. The patched ARMJIT_Memory.cpp retains the Android ashmem/fastmem fix
#      and contains zero legacy StaticAot symbols.
#   3. In a developer checkout, the submodule's local modifications match the
#      committed patch exactly.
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

[ -d "$submodule_rel" ] || fail "core submodule missing at $submodule_rel"
[ -f "$patch_arg" ] || fail "core patch missing: $patch_arg"
patch_file="$(resolve_path "$patch_arg")"
[ -s "$patch_file" ] || fail "core patch is empty: $patch_arg"
grep -q '^diff --git ' "$patch_file" || fail "core patch does not look like a git diff: $patch_arg"

pinned="$(git ls-tree HEAD -- "$submodule_rel" | awk '{print $3}')"
[ -n "$pinned" ] || fail "could not read pinned core submodule commit from HEAD"
if ! git -C "$submodule_rel" cat-file -e "${pinned}^{commit}" 2>/dev/null; then
  fail "pinned core commit ${pinned:0:12} is unavailable in $submodule_rel"
fi

git_dir="$(git -C "$submodule_rel" rev-parse --absolute-git-dir)"
tmp_index="${git_dir}/flip-verify-patch-index.$$"
tmp_mem="${git_dir}/flip-verify-ARMJIT_Memory.$$"
tmp_local="${git_dir}/flip-verify-local-diff.$$"
cleanup() {
  rm -f "$tmp_index" "$tmp_index.lock" "$tmp_mem" "$tmp_local" 2>/dev/null || true
}
trap cleanup EXIT

rm -f "$tmp_index"
GIT_INDEX_FILE="$tmp_index" git -C "$submodule_rel" read-tree "$pinned" \
  || fail "failed to read pinned core tree ${pinned:0:12} into a temporary index"

if ! GIT_INDEX_FILE="$tmp_index" git -C "$submodule_rel" apply --cached --check "$patch_file"; then
  fail "core patch does NOT apply cleanly to pinned core commit ${pinned:0:12}: $patch_arg"
fi

GIT_INDEX_FILE="$tmp_index" git -C "$submodule_rel" apply --cached "$patch_file" \
  || fail "core patch failed to apply after --check succeeded"

GIT_INDEX_FILE="$tmp_index" git -C "$submodule_rel" show :src/ARMJIT_Memory.cpp > "$tmp_mem" \
  || fail "patched tree is missing src/ARMJIT_Memory.cpp"

grep -q 'fastmemMapped' "$tmp_mem" \
  || fail "patched src/ARMJIT_Memory.cpp is missing the Android fastmem mapping fix"

if grep -q 'StaticAot' "$patch_file"; then
  fail "core patch still contains removed StaticAot hooks"
fi

echo "OK: clean Android fastmem core patch applies to pinned submodule commit ${pinned:0:12}"

sub_head="$(git -C "$submodule_rel" rev-parse HEAD)"
if [ "$sub_head" != "$pinned" ]; then
  fail "submodule HEAD ${sub_head:0:12} does not match pinned commit ${pinned:0:12}"
fi

dirty="$(git -C "$submodule_rel" status --porcelain --untracked-files=no)"
if [ -n "$dirty" ]; then
  git -C "$submodule_rel" diff HEAD --no-color > "$tmp_local" \
    || fail "could not read local submodule diff"
  if ! cmp -s "$patch_file" "$tmp_local"; then
    fail "local submodule modifications do not match $patch_arg"
  fi
  echo "OK: local submodule modifications match committed core patch"
fi
