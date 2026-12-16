#!/usr/bin/env bash
# Restore precisely the API submodule referenced by the supplied source archive.
set -euo pipefail
cd "$(dirname "$0")/.."
UPSTREAM=b844bc491f1790c72328e1a8e5b2349f8978f0ea
temp="$(mktemp -d)"
trap 'rm -rf "$temp"' EXIT
git -C "$temp" init -q
git -C "$temp" fetch --depth=1 https://github.com/RikkaApps/Shizuku.git "$UPSTREAM"
pin="$(git -C "$temp" ls-tree FETCH_HEAD api | awk '$1=="160000" && $2=="commit" {print $3}')"
[[ "$pin" =~ ^[0-9a-f]{40}$ ]] || { echo "Missing upstream API submodule commit" >&2; exit 1; }
echo "Pinned API revision: $pin"
if [[ -e api/manifest.gradle ]]; then
  echo "api already materialized; refusing to overwrite local source" >&2
  exit 1
fi
mkdir -p api
git -C api init -q
git -C api fetch --depth=1 https://github.com/RikkaApps/Shizuku-API.git "$pin"
git -C api checkout --detach FETCH_HEAD
git -C api -c protocol.file.allow=never submodule update --init --recursive
test -f api/manifest.gradle
# Keep upstream API types, but isolate application identity and permission names.
python3 - <<'PY'
from pathlib import Path
mapping = {
    "moe.shizuku.privileged.api": "org.autoshizu.tecno.fork",
    "moe.shizuku.manager.permission": "org.autoshizu.tecno.fork.permission",
    "rikka.shizuku.intent.action.REQUEST_BINDER": "org.autoshizu.tecno.fork.intent.action.REQUEST_BINDER",
    "shizuku_server": "autoshizu_server",
    "shizuku_starter": "autoshizu_starter",
}
for p in Path("api").rglob("*"):
    if p.is_file() and ".git" not in p.parts and p.suffix in (".java", ".kt", ".aidl", ".xml", ".gradle", ".kts", ".cpp", ".c", ".h", ".properties", ".pro"):
        before = p.read_text(encoding="utf-8")
        after = before
        for old, new in mapping.items():
            after = after.replace(old, new)
        if before != after:
            p.write_text(after, encoding="utf-8")
PY
printf '%s\n' "$pin" > api/.autoshizu-upstream-revision
