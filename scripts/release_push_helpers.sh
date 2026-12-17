#!/usr/bin/env bash
# Safe, non-interactive GitHub push / CI / release helpers for Flip Native.
#
# The token is loaded once from `git credential fill` into the FLIP_TOKEN
# environment variable and is NEVER printed, logged, written to the repo, or
# embedded in a remote URL. Pushes authenticate through a throwaway GIT_ASKPASS
# script (mode 700) that only echoes the environment variable, and the script
# is removed on exit. `gh` calls receive GH_TOKEN from the same environment.
#
# Usage:
#   scripts/release_push_helpers.sh check
#       Verify git credential fill + askpass ls-remote + gh API auth.
#   scripts/release_push_helpers.sh push <refspec> [<refspec> ...]
#       Push refspecs to the Flip Native GitHub repo with GIT_ASKPASS auth
#       (for example: push HEAD:main refs/tags/v0.1.53-alpha).
#   scripts/release_push_helpers.sh gh <gh args...>
#       Run any gh command with GH_TOKEN set.
#   scripts/release_push_helpers.sh verify-release <tag> <version>
#       Confirm main/tag CI runs are green and the release asset exists.
#
# Overrides (optional): FLIP_REPO_SLUG, FLIP_REPO_URL, FLIP_GH_USER.
# If `check` fails because no credential is available, do not try to work
# around it with a token pasted into the chat/shell history: ask Phat to
# configure the credential helper (see docs/FLIP_NATIVE_DEV_CONTEXT.md).
set -euo pipefail

repo_slug="${FLIP_REPO_SLUG:-1738cordless/Flip-Native}"
repo_url="${FLIP_REPO_URL:-https://github.com/${repo_slug}.git}"
gh_user="${FLIP_GH_USER:-1738cordless}"

flip_askpass=""
flip_token_from_helper=""

cleanup() {
  if [ -n "$flip_askpass" ] && [ -f "$flip_askpass" ]; then
    rm -f "$flip_askpass"
  fi
  if [ -n "$flip_token_from_helper" ]; then
    unset FLIP_TOKEN
  fi
}
trap cleanup EXIT

die() {
  echo "release_push_helpers: ERROR: $*" >&2
  exit 1
}

load_token() {
  if [ -n "${FLIP_TOKEN:-}" ]; then
    return 0
  fi
  local creds="" pw=""
  creds="$(printf 'protocol=https\nhost=github.com\nusername=%s\n\n' "$gh_user" \
    | GIT_TERMINAL_PROMPT=0 timeout 20 git credential fill 2>/dev/null || true)"
  pw="$(printf '%s\n' "$creds" | awk -F= '/^password=/{print substr($0, index($0, "=") + 1); exit}')"
  unset creds
  if [ -z "$pw" ]; then
    die "no GitHub credential returned by 'git credential fill' (helper: $(git config --get credential.helper 2>/dev/null || echo unset)). Safe fallback: ask Phat to configure GitHub credentials for the coder profile; never paste a token into chat or commit one."
  fi
  export FLIP_TOKEN="$pw"
  unset pw
  flip_token_from_helper=1
}

setup_askpass() {
  load_token
  flip_askpass="$(mktemp "${TMPDIR:-/tmp}/flip-askpass.XXXXXX")"
  chmod 700 "$flip_askpass"
  cat > "$flip_askpass" <<'EOF'
#!/bin/sh
case "$1" in
  *Username*) printf '%s\n' "${FLIP_GH_USER:-1738cordless}" ;;
  *Password*) printf '%s\n' "$FLIP_TOKEN" ;;
  *) printf '\n' ;;
esac
EOF
  # Native Windows git cannot spawn an MSYS path like /tmp/flip-askpass.*
  # ("cannot spawn ...: No such file or directory"). Pass a native path
  # (C:/Users/.../Temp/...) when cygpath is available.
  local askpass_path="$flip_askpass"
  if command -v cygpath >/dev/null 2>&1; then
    askpass_path="$(cygpath -m "$flip_askpass")"
  fi
  export GIT_ASKPASS="$askpass_path"
  export GIT_TERMINAL_PROMPT=0
  export FLIP_GH_USER="$gh_user"
}

run_gh() {
  load_token
  GH_TOKEN="$FLIP_TOKEN" gh "$@"
}

cmd_check() {
  setup_askpass
  echo "git credential fill: ok (token loaded into environment, not printed)"
  local head
  head="$(timeout 45 git -c credential.helper= ls-remote "$repo_url" HEAD refs/heads/main | sed -E 's/\t/ /g')"
  [ -n "$head" ] || die "git ls-remote returned no refs (transport failed)"
  echo "git ls-remote: ok (note: anonymous on a public repo, does not prove the token)"
  printf '%s\n' "$head" | sed 's/^/  /'
  # A dry-run push to a throwaway branch is the real auth proof: receive-pack
  # requires an authenticated user with push permission, and --dry-run writes
  # nothing. It also proves the askpass script actually spawned.
  local dryrun
  if ! dryrun="$(timeout 90 git -c credential.helper= push --dry-run "$repo_url" HEAD:refs/heads/flip-native-auth-probe 2>&1)"; then
    printf '%s\n' "$dryrun" >&2
    die "authenticated git push dry-run failed (token/askpass rejected; see docs/FLIP_NATIVE_DEV_CONTEXT.md fallback)"
  fi
  echo "git push auth (GIT_ASKPASS, dry-run): ok"
  local login scopes permissions
  login="$(run_gh api user --jq .login)"
  [ "$login" = "$gh_user" ] || die "gh authenticated as '$login', expected '$gh_user'"
  permissions="$(run_gh api "repos/$repo_slug" --jq .permissions.push)"
  [ "$permissions" = "true" ] || die "gh token user '$login' lacks push permission on $repo_slug"
  scopes="$(run_gh api -i user 2>/dev/null | tr -d '\r' | awk -F': ' 'tolower($1)=="x-oauth-scopes"{print $2; exit}')"
  local scopes_norm
  if [ -z "$scopes" ]; then scopes="unknown"; fi
  scopes_norm="$(printf '%s' "$scopes" | tr -d ' ')"
  case ",$scopes_norm," in
    *,repo,*) ;;
    *) die "gh token scopes do not include 'repo' (scopes: $scopes); push/release will fail" ;;
  esac
  case ",$scopes_norm," in
    *,workflow,*) ;;
    *) echo "release_push_helpers: WARNING: gh token lacks 'workflow' scope; pushing workflow changes will fail" >&2 ;;
  esac
  echo "gh CLI (GH_TOKEN): ok (user=$login, repo push permission=true, scopes=$scopes)"
}

cmd_push() {
  [ "$#" -ge 1 ] || die "usage: release_push_helpers.sh push <refspec> [<refspec> ...]"
  local ref
  for ref in "$@"; do
    case "$ref" in
      --force*|-f|--delete|-d) die "refusing destructive push option '$ref' from the helper" ;;
    esac
  done
  setup_askpass
  # -c credential.helper= bypasses the OS credential manager (which can pop a
  # prompt or hang in headless worker shells) so GIT_ASKPASS answers directly.
  timeout 180 git -c credential.helper= push "$repo_url" "$@"
}

cmd_verify_release() {
  [ "$#" -eq 2 ] || die "usage: release_push_helpers.sh verify-release <tag> <version>"
  local tag="$1" version="$2" asset="flip-native.${2}.apk"
  local main_json tag_json release_json py="${PYTHON:-python3}"
  main_json="$(run_gh run list --repo "$repo_slug" --branch main --limit 1 --json databaseId,status,conclusion,headSha,displayTitle)"
  RUN_JSON="$main_json" RUN_LABEL="main run" "$py" - <<'PY'
import json, os
runs = json.loads(os.environ["RUN_JSON"])
if not runs:
    raise SystemExit(os.environ["RUN_LABEL"] + ": no CI runs found")
r = runs[0]
print(f'{os.environ["RUN_LABEL"]}: id={r["databaseId"]} status={r["status"]} conclusion={r["conclusion"]} sha={r["headSha"][:12]}')
if r["status"] != "completed" or r["conclusion"] != "success":
    raise SystemExit(os.environ["RUN_LABEL"] + " CI run is not green")
PY
  tag_json="$(run_gh run list --repo "$repo_slug" --branch "$tag" --limit 1 --json databaseId,status,conclusion,headSha,displayTitle)"
  RUN_JSON="$tag_json" RUN_LABEL="tag run" "$py" - <<'PY'
import json, os
runs = json.loads(os.environ["RUN_JSON"])
if not runs:
    raise SystemExit(os.environ["RUN_LABEL"] + ": no CI runs found")
r = runs[0]
print(f'{os.environ["RUN_LABEL"]}:  id={r["databaseId"]} status={r["status"]} conclusion={r["conclusion"]} sha={r["headSha"][:12]}')
if r["status"] != "completed" or r["conclusion"] != "success":
    raise SystemExit(os.environ["RUN_LABEL"] + " CI run is not green")
PY
  release_json="$(run_gh release view "$tag" --repo "$repo_slug" --json url,isPrerelease,assets)"
  RELEASE_JSON="$release_json" ASSET="$asset" "$py" - <<'PY'
import json, os
rel = json.loads(os.environ["RELEASE_JSON"])
asset = os.environ["ASSET"]
match = [a for a in rel["assets"] if a["name"] == asset]
if not match:
    names = ", ".join(a["name"] for a in rel["assets"]) or "(none)"
    raise SystemExit(f"release asset {asset} missing; assets: {names}")
a = match[0]
print(f'release: prerelease={rel["isPrerelease"]} url={rel["url"]}')
print(f'asset:   {a["name"]} size={a["size"]} bytes')
if a["size"] <= 0:
    raise SystemExit("release asset is empty")
PY
}

cmd="${1:-}"
shift || true
case "$cmd" in
  check) cmd_check ;;
  push) cmd_push "$@" ;;
  gh) [ "$#" -ge 1 ] || die "usage: release_push_helpers.sh gh <gh args...>"; run_gh "$@" ;;
  verify-release) cmd_verify_release "$@" ;;
  ""|-h|--help|help)
    sed -n '2,32p' "$0" | sed 's/^# \{0,1\}//'
    ;;
  *) die "unknown command '$cmd' (try --help)" ;;
esac
