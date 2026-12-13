#!/bin/sh
# usage: sh release.sh [zip]   (zip defaults to nothing; pass it to unzip first)

REPO_DIR="/data/data/com.termux/files/home/StyrixPlayer/"

ZIP_FILE=""
if [ -n "$1" ]; then
  case "$1" in
    /*) ZIP_FILE="$1" ;;
    *)  ZIP_FILE="$PWD/$1" ;;
  esac
fi

cd "$REPO_DIR" || exit 1
[ -n "$ZIP_FILE" ] && { unzip -o "$ZIP_FILE" || exit 1; }

V=$(grep -o 'versionName "[^"]*"' app/build.gradle | cut -d'"' -f2)
[ -z "$V" ] && { echo "no versionName found"; exit 1; }

git add -A
git diff --cached --quiet || git commit -m "v$V" || exit 1
git push || exit 1
git tag "v$V" 2>/dev/null || echo "tag v$V already exists locally"
git push origin "v$V" && echo "pushed v$V, watch the Actions tab"
