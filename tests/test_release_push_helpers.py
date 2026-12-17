#!/usr/bin/env python3
"""Host source-guard + behavioral checks for the non-interactive push helper.

No token is read or printed by this suite. It verifies the helper's safety
properties (token only in the environment, throwaway askpass cleaned up on
exit, GH_TOKEN passed to gh, refusals for destructive pushes), the documented
push/release flow, and the release version/changelog consistency. The one
behavioral case runs the helper with an empty git config so no credential
exists, asserting the safe-fallback error path.
"""
import os
import subprocess
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
HELPER = ROOT / "scripts/release_push_helpers.sh"
DOCS = (ROOT / "docs/FLIP_NATIVE_DEV_CONTEXT.md").read_text(encoding="utf-8")
README = (ROOT / "README.md").read_text(encoding="utf-8")
GRADLE = (ROOT / "android/app/build.gradle.kts").read_text(encoding="utf-8")
VERSION = (ROOT / "profiles/VERSION").read_text(encoding="utf-8").strip()
WORKFLOW = (ROOT / ".github/workflows/android-build.yml").read_text(encoding="utf-8")
SCRIPT = HELPER.read_text(encoding="utf-8")

checks = []


def check(name, condition):
    checks.append((name, bool(condition)))


def run_helper(args, env=None, timeout=40):
    return subprocess.run(
        ["bash", str(HELPER), *args],
        cwd=str(ROOT), capture_output=True, text=True, env=env, timeout=timeout,
    )


# --- Helper exists, is executable, parses ------------------------------------
check("helper script exists and is executable", HELPER.is_file() and os.access(HELPER, os.X_OK))
syntax = subprocess.run(["bash", "-n", str(HELPER)], capture_output=True, text=True)
check("helper passes bash syntax check", syntax.returncode == 0 and not syntax.stderr.strip())
help_run = run_helper(["--help"])
check("helper --help documents check/push/gh/verify-release",
      help_run.returncode == 0 and all(cmd in help_run.stdout for cmd in ("check", "push", "gh", "verify-release")))

# --- Token handling safety ----------------------------------------------------
check("token loaded via git credential fill with prompt disabled",
      "git credential fill" in SCRIPT and "GIT_TERMINAL_PROMPT=0" in SCRIPT and "timeout 20" in SCRIPT)
check("askpass file is created with mktemp and mode 700",
      'mktemp "${TMPDIR:-/tmp}/flip-askpass.XXXXXX"' in SCRIPT and 'chmod 700 "$flip_askpass"' in SCRIPT)
help_out = run_helper(["--help"]).stdout
askpass_block = SCRIPT.split("<<'EOF'", 1)[1].split("\nEOF", 1)[0] if "<<'EOF'" in SCRIPT else ""
outside_askpass = SCRIPT.replace(askpass_block, "")
check("askpass script reads only the env var and never embeds a token value",
      "printf '%s\\n' \"$FLIP_TOKEN\"" in askpass_block
      and "gho_" not in SCRIPT and "ghp_" not in SCRIPT and "github_pat_" not in SCRIPT)
check("askpass file is removed on exit via trap",
      "trap cleanup EXIT" in SCRIPT and 'rm -f "$flip_askpass"' in SCRIPT)
check("token is never echoed to stdout/stderr and xtrace is not enabled",
      'echo "$FLIP_TOKEN"' not in outside_askpass and "echo $FLIP_TOKEN" not in outside_askpass
      and "set -x" not in SCRIPT and "set -ex" not in SCRIPT
      and "gho_" not in help_out and "ghp_" not in help_out)
check("remote URL is built without credentials",
      'repo_url="${FLIP_REPO_URL:-https://github.com/${repo_slug}.git}"' in SCRIPT and "@github.com" not in SCRIPT)
check("GIT_ASKPASS and GIT_TERMINAL_PROMPT are exported for git",
      'export GIT_ASKPASS="$askpass_path"' in SCRIPT and "export GIT_TERMINAL_PROMPT=0" in SCRIPT)
check("gh invocations receive GH_TOKEN from the loaded token",
      'GH_TOKEN="$FLIP_TOKEN" gh "$@"' in SCRIPT)
check("helper refuses destructive force/delete push flags",
      '--force*|-f|--delete|-d' in SCRIPT and "refusing destructive push option" in SCRIPT)
check("helper verifies repo scope and warns when workflow scope is missing",
      '*,repo,*' in SCRIPT and "x-oauth-scopes" in SCRIPT and '*,workflow,*' in SCRIPT)
check("helper bypasses OS credential manager for ls-remote and push",
      SCRIPT.count("-c credential.helper=") >= 2)
check("helper converts askpass path to native Windows form via cygpath and dry-run probes auth",
      'cygpath -m "$flip_askpass"' in SCRIPT and "push --dry-run" in SCRIPT
      and "flip-native-auth-probe" in SCRIPT and ".permissions.push" in SCRIPT)
check("docs document the Windows askpass path and anonymous ls-remote caveat",
      "cygpath -m" in DOCS and "anonymously" in DOCS and "push --dry-run" in DOCS
      and "cannot spawn" in DOCS)
check("verify-release checks main run, tag run, and release asset",
      "--branch main" in SCRIPT and '--branch "$tag"' in SCRIPT
      and "gh release view" in SCRIPT and "release asset" in SCRIPT)

# --- Behavioral: no credential -> safe fallback error, no hang/secret ---------
with tempfile.TemporaryDirectory() as td:
    env = dict(os.environ)
    for key in ("FLIP_TOKEN", "GIT_ASKPASS", "GH_TOKEN", "SSH_ASKPASS", "GIT_CONFIG"):
        env.pop(key, None)
    empty_cfg = Path(td) / "gitconfig"
    empty_cfg.write_text("", encoding="utf-8")
    env.update({
        "HOME": td, "USERPROFILE": td,
        "GIT_CONFIG_GLOBAL": str(empty_cfg), "GIT_CONFIG_NOSYSTEM": "1",
        "FLIP_ASKPASS": "",
    })
    res = run_helper(["check"], env=env, timeout=40)
    combined = res.stdout + res.stderr
    check("missing credential fails fast with safe-fallback guidance (no hang)",
          res.returncode != 0 and "git credential fill" in combined
          and "ask Phat" in combined and "never paste a token" in combined)
    check("safe-fallback error output never looks like a token",
          "gho_" not in combined and "ghp_" not in combined and "github_pat_" not in combined)
    force = run_helper(["push", "--force", "HEAD:main"], env=env)
    check("push --force is refused before any network/credential use",
          force.returncode != 0 and "refusing destructive push option" in force.stderr
          and "no GitHub credential" not in force.stderr)
    leftover = list(Path(td).glob("flip-askpass.*"))
    check("no askpass files are left behind", not leftover)

# --- Documentation of the exact verified flow --------------------------------
check("docs document the verified helper and raw GIT_ASKPASS sequence",
      "scripts/release_push_helpers.sh" in DOCS and "git credential fill" in DOCS
      and "GIT_ASKPASS" in DOCS and "git -c credential.helper= push --dry-run" in DOCS
      and "git -c credential.helper= push https://github.com" in DOCS
      and "gh run watch <id> --exit-status" in DOCS)
check("docs document GH_TOKEN gh verification and token scopes",
      "GH_TOKEN=$FLIP_TOKEN" in DOCS and "gist, repo, workflow" in DOCS
      and "read:org" in DOCS)
check("docs document the stale remote-tracking-ref caveat",
      "refs/remotes/origin" in DOCS and "headSha" in DOCS)
check("docs document safe credential fallback asking Phat",
      "ask Phat" in DOCS and "credential.helper manager" in DOCS
      and "Never paste a token" in DOCS)
check("docs keep the never-print-tokens rule",
      "never print the token" in DOCS.lower() or "never print tokens" in DOCS.lower())
check("workflow has no embedded token/credential literals",
      "ghp_" not in WORKFLOW and "gho_" not in WORKFLOW and "@github.com" not in WORKFLOW)

# --- Version / changelog consistency -----------------------------------------
check("gradle versionCode/versionName bumped to 54 / 0.1.53",
      "versionCode = 54" in GRADLE and 'versionName = "0.1.53"' in GRADLE)
check("profiles/VERSION is 0.1.53-alpha", VERSION == "0.1.53-alpha")
check("README badge/note/supported-games all show 0.1.53-alpha",
      "release-0.1.53--alpha" in README and "**Flip Native `0.1.53-alpha`**" in README
      and "Flip Native **0.1.53-alpha** ships with" in README)
check("README changelog has a v0.1.53 entry naming the helper and docs",
      "**v0.1.53 — Verified Non-Interactive Push & Release Flow**" in README
      and "scripts/release_push_helpers.sh" in README
      and "tests/test_release_push_helpers.py" in README)

failed = [name for name, ok in checks if not ok]
for name, ok in checks:
    print(("PASS " if ok else "FAIL ") + name)
print(f"\n{len(checks) - len(failed)}/{len(checks)} checks passed")
if failed:
    raise SystemExit(1)
