#!/usr/bin/env bash
# Branches and worktrees, named by the rules in AGENTS.md ("Branches and worktrees").
#
#   tool/worktree.sh new <type> <scope> <slug> [base]   # base defaults to origin/main
#   tool/worktree.sh rm <branch>                        # after the branch is merged
#   tool/worktree.sh clean [--yes]                      # list merged branches; delete with --yes
#
# Branch:   <type>/<scope>-<slug>                  e.g. feat/body-measurements-log-sheet
# Worktree: ~/.t3/worktrees/pewceps/<type>-<scope>-<slug>
set -euo pipefail

TYPES="feat fix refactor test chore docs plan"
MAX_WORKTREES=20
ROOT="$(git rev-parse --path-format=absolute --git-common-dir)/.."
ROOT="$(cd "$ROOT" && pwd)"
WT_HOME="$HOME/.t3/worktrees/pewceps"

die() { echo "error: $*" >&2; exit 1; }
kebab() { [[ "$1" =~ ^[a-z0-9]+(-[a-z0-9]+)*$ ]]; }
g() { git -C "$ROOT" "$@"; }
wt_dir() { echo "$WT_HOME/${1//\//-}"; }
open_worktrees() { g worktree list --porcelain | grep -c '^worktree ' | awk '{print $1-1}'; }

cmd_new() {
  [[ $# -ge 3 ]] || die "usage: worktree.sh new <type> <scope> <slug> [base]"
  local type="$1" scope="$2" slug="$3" base="${4:-origin/main}"
  [[ " $TYPES " == *" $type "* ]] || die "type must be one of: $TYPES"
  kebab "$scope" || die "scope must be lowercase kebab-case (body-measurements, core-ui, repo)"
  kebab "$slug" || die "slug must be lowercase kebab-case (log-sheet)"

  local branch="$type/$scope-$slug" dir
  dir="$(wt_dir "$branch")"
  [[ ${#branch} -le 50 ]] || die "branch name over 50 chars: $branch"
  g show-ref --verify --quiet "refs/heads/$branch" && die "branch exists: $branch"
  [[ -e "$dir" ]] && die "path exists: $dir"
  [[ $(open_worktrees) -lt $MAX_WORKTREES ]] || die "already $MAX_WORKTREES worktrees open; finish one first"

  g fetch --quiet --prune origin
  mkdir -p "$WT_HOME"
  g worktree add --no-track -b "$branch" "$dir" "$base"

  # Git-ignored files a build needs.
  for f in local.properties keystore.properties; do
    [[ -f "$ROOT/$f" ]] && cp "$ROOT/$f" "$dir/$f"
  done
  if [[ ! -f "$dir/local.properties" ]]; then
    echo "sdk.dir=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Library/Android/sdk}}" > "$dir/local.properties"
  fi

  echo "branch:   $branch (from $base)"
  echo "worktree: $dir"
}

cmd_rm() {
  [[ $# -eq 1 ]] || die "usage: worktree.sh rm <branch>"
  local branch="$1" dir
  dir="$(wt_dir "$branch")"
  # git refuses to remove a worktree with uncommitted changes, and -d refuses an unmerged branch.
  [[ -d "$dir" ]] && g worktree remove "$dir"
  g branch -d "$branch"
  g worktree prune
  echo "removed $branch. Remote: git push origin --delete $branch"
}

cmd_clean() {
  local yes="${1:-}"
  g fetch --quiet --prune origin
  g worktree prune
  local local_b remote_b
  local_b="$(g branch --format='%(refname:short)' --merged origin/main | grep -vx main || true)"
  remote_b="$(g branch -r --format='%(refname:short)' --merged origin/main \
    | grep -v -e '^origin/main$' -e '^origin/HEAD$' -e '^origin$' | sed 's#^origin/##' || true)"

  echo "merged local branches:";  echo "${local_b:-  (none)}"  | sed 's/^/  /'
  echo "merged remote branches:"; echo "${remote_b:-  (none)}" | sed 's/^/  /'
  echo "open worktrees:"; g worktree list | tail -n +2 | sed 's/^/  /'

  [[ "$yes" == "--yes" ]] || { echo "dry run. Re-run with --yes to delete the merged branches above."; return; }
  local b
  for b in $local_b; do cmd_rm "$b"; done
  for b in $remote_b; do g push --quiet origin --delete "$b" && echo "deleted origin/$b"; done
}

case "${1:-}" in
  new)   shift; cmd_new "$@" ;;
  rm)    shift; cmd_rm "$@" ;;
  clean) shift; cmd_clean "$@" ;;
  *)     die "usage: worktree.sh new <type> <scope> <slug> [base] | rm <branch> | clean [--yes]" ;;
esac
