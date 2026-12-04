#!/usr/bin/env bash
# Copyright (c) Tailscale Inc & AUTHORS
# SPDX-License-Identifier: BSD-3-Clause
#
# Fork-only helper for .github/workflows/upstream-sync.yml.
#
#   upstream-sync.sh pick            print the upstream stable tag to merge, or nothing
#   upstream-sync.sh merge <tag>     merge it; exit 0 merged, 2 conflict (files on stdout)
#
# Expects an `upstream` remote whose tags have been fetched.
set -euo pipefail
cd "$(dirname "$0")/.."

# Upstream release tags look like 1.106.4-t88274021a-g546ee14c9; even minors are stable.
STABLE_RE='^1\.[0-9]*[02468]\.[0-9]+-t[0-9a-f]+-g[0-9a-f]+$'
# Conflicts in these resolve to upstream's side, if the fork never changed them.
GO_FILES=(go.mod go.sum go.toolchain.rev)

# X.Y.Z of the tailscale.com pin, e.g. 1.106.4 (pseudo-versions keep their X.Y.Z prefix).
pinned_version() {
  awk '$1 == "tailscale.com" { sub(/^v/, "", $2); print $2; exit }' go.mod | cut -d- -f1
}

# Succeeds if version $1 >= version $2.
version_ge() {
  [ "$(printf '%s\n%s\n' "$1" "$2" | sort -V | head -n1)" = "$2" ]
}

pick() {
  local pin tag
  pin=$(pinned_version)
  tag=$(git tag -l | grep -E "$STABLE_RE" | sort -V | tail -n1 || true)
  [ -n "$tag" ] || return 0
  if git merge-base --is-ancestor "$tag" HEAD; then
    return 0
  fi
  if ! version_ge "${tag%%-*}" "$pin"; then
    echo "newest stable $tag is below the pinned tailscale.com $pin; skipping" >&2
    return 0
  fi
  echo "$tag"
}

# Newest stable upstream tag already merged into HEAD (the base the fork last synced to).
last_merged() {
  git tag -l | grep -E '^1\.[0-9]+\.[0-9]+-t[0-9a-f]+-g[0-9a-f]+$' | sort -V -r |
    while read -r t; do
      if git merge-base --is-ancestor "$t" HEAD; then
        echo "$t"
        break
      fi
    done
}

merge() {
  local tag=$1 base conflicts f rest=()
  base=$(last_merged)
  if git merge --no-ff --signoff -m "Merge upstream $tag into fork" "$tag" >/dev/null 2>&1; then
    return 0
  fi
  conflicts=$(git diff --name-only --diff-filter=U)
  for f in $conflicts; do
    if printf '%s\n' "${GO_FILES[@]}" | grep -qxF "$f" &&
      [ -n "$base" ] && git diff --quiet "$base" HEAD -- "$f"; then
      git checkout --theirs -- "$f"
      git add -- "$f"
    else
      rest+=("$f")
    fi
  done
  if [ ${#rest[@]} -gt 0 ]; then
    git merge --abort
    printf '%s\n' "${rest[@]}"
    return 2
  fi
  git commit --no-edit --cleanup=strip --signoff >/dev/null
}

case "${1:-}" in
pick) pick ;;
merge) merge "${2:?usage: $0 merge <tag>}" ;;
*)
  echo "usage: $0 pick | merge <tag>" >&2
  exit 64
  ;;
esac
