#!/usr/bin/env bash
# Verify and squash the exact PR commit currently checked out.
set -euo pipefail
cd "$(git rev-parse --show-toplevel)"
pr=${1:?Usage: scripts/ship-pr.sh PR_NUMBER}
[[ "$pr" =~ ^[0-9]+$ ]] || { echo "Expected a pull request number." >&2; exit 2; }
repo=$(gh repo view --json nameWithOwner --jq .nameWithOwner)
fields=$(gh pr view "$pr" --repo "$repo" --json state,baseRefName,headRefOid --jq '[.state,.baseRefName,.headRefOid] | @tsv')
IFS=$'\t' read -r state base head <<< "$fields"
[[ "$state" == OPEN ]] || { echo "Expected an open pull request." >&2; exit 2; }
[[ "$(git rev-parse HEAD)" == "$head" && -z "$(git status --porcelain)" ]] || { echo "Check out the clean PR commit before shipping." >&2; exit 2; }
git fetch --quiet origin "$base"
base_sha=$(git rev-parse FETCH_HEAD)
git merge-base --is-ancestor "$base_sha" "$head" || { echo "Update this branch with the current base first." >&2; exit 2; }
scripts/verify.sh
git fetch --quiet origin "$base"
[[ "$(git rev-parse FETCH_HEAD)" == "$base_sha" && -z "$(git status --porcelain)" ]] || { echo "The base or checkout changed during verification." >&2; exit 2; }
if [[ "$(gh pr view "$pr" --repo "$repo" --json isDraft --jq .isDraft)" == true ]]; then
  gh pr ready "$pr" --repo "$repo"
fi
gh pr merge "$pr" --repo "$repo" --squash --match-head-commit "$head"
