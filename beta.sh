#!/bin/sh
# usage: sh beta.sh [zip]
# Puts the zip on the "beta" branch (main is not touched) and pushes it. GitHub then builds a signed test
# APK and publishes it as a pre-release you can install. When it works, run: sh release.sh <the same zip>

REPO_DIR="/data/data/com.termux/files/home/StyrixPlayer/"

ZIP_FILE=""
if [ -n "$1" ]; then
  case "$1" in
    /*) ZIP_FILE="$1" ;;
    *)  ZIP_FILE="$PWD/$1" ;;
  esac
fi

cd "$REPO_DIR" || exit 1
[ -n "$(git status --porcelain)" ] && { echo "You have uncommitted changes here. Commit or discard them first."; exit 1; }

START=$(git rev-parse --abbrev-ref HEAD)
git fetch origin || exit 1
git checkout -B beta origin/main || exit 1

if [ -n "$ZIP_FILE" ]; then
  unzip -o "$ZIP_FILE" || { git checkout "$START"; exit 1; }
fi

git add -A
VER=$(grep -o 'versionName "[^"]*"' app/build.gradle | cut -d'"' -f2)
git diff --cached --quiet || git commit -m "Beta ${VER:-build}" || { git checkout "$START"; exit 1; }
git push -f origin beta || { git checkout "$START"; exit 1; }
git checkout "$START"
echo "pushed to beta. Watch the Actions tab; the APK shows up under Releases as a pre-release."
