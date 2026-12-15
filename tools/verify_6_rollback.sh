#!/usr/bin/env bash
# Verify every reverse patch against a temporary Git index. No checkout, switch, reset or write to tracked files.
set -euo pipefail

base=0dd85250435abbd587ec6c2e48bea755d0233f34
cd "$(git rev-parse --show-toplevel)"
candidate=$(git rev-parse --verify --end-of-options "${1:-HEAD}^{commit}")
test "$(git rev-parse 'v5.3.1^{commit}')" = "$base"
git merge-base --is-ancestor "$base" "$candidate"
if [[ $(git rev-list --count --merges "$base..$candidate") != 0 ]]; then
    echo "This check only covers the linear Aster 6 release series." >&2
    exit 2
fi

scratch=$(mktemp -d "${TMPDIR:-/tmp}/aster-rollback.XXXXXXXX")
cleanup_rollback_index() {
    local entry
    for entry in index index.lock commits step.patch; do
        if [[ -f "$scratch/$entry" ]]; then unlink "$scratch/$entry"; fi
    done
    rmdir "$scratch"
}
trap cleanup_rollback_index EXIT
export GIT_INDEX_FILE="$scratch/index"
git read-tree "$candidate"
git rev-list "$base..$candidate" >"$scratch/commits"
count=0
while IFS= read -r commit; do
    parent=$(git rev-parse "$commit^")
    git diff --no-ext-diff --no-textconv --no-renames --binary --full-index "$parent" "$commit" >"$scratch/step.patch"
    if [[ -s "$scratch/step.patch" ]]; then
        git apply --reverse --cached --whitespace=nowarn "$scratch/step.patch"
    fi
    tree=$(git write-tree)
    if [[ $tree != "$(git rev-parse "$parent^{tree}")" ]]; then
        echo "Reverse patch mismatch at $commit" >&2
        exit 1
    fi
    echo "$commit -> $parent OK"
    count=$((count + 1))
done <"$scratch/commits"
test "$(git write-tree)" = "$(git rev-parse "$base^{tree}")"
echo "Verified $count steps from $candidate to $base"
echo "Restored source tree $(git write-tree)"
