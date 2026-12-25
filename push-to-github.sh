#!/usr/bin/env bash
# Push the RustTube-Android Rust-core port to a new GitHub repo and trigger the
# GitHub Actions APK build. Run from anywhere; requires `gh` authenticated.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")" && pwd)"
REPO_NAME="${1:-rusttube-android-rust-core}"

cd "$ROOT"

if ! command -v gh >/dev/null 2>&1; then
  echo "gh belum terpasang. Install dulu: pkg install gh  (atau https://cli.github.com)"
  exit 1
fi

if ! gh auth status >/dev/null 2>&1; then
  echo "Belum login GitHub. Jalankan: gh auth login"
  exit 1
fi

if [ ! -d .git ]; then
  git init -b main
fi

git add -A
if ! git diff --cached --quiet; then
  git -c user.name="${GIT_AUTHOR_NAME:-RustTube Android}" \
      -c user.email="${GIT_AUTHOR_EMAIL:-rusttube-android@local}" \
      commit -m "Initial Rust core + thin Android shell port"
fi

if ! gh repo view "$REPO_NAME" >/dev/null 2>&1; then
  gh repo create "$REPO_NAME" --public --source=. --remote=origin
else
  git remote add origin "https://github.com/$(gh api user --jq .login)/$REPO_NAME.git" 2>/dev/null || true
fi

git push -u origin main
echo
echo "Push berhasil. Buka Actions di:"
gh repo view --web
