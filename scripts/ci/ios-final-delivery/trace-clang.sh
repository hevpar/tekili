#!/usr/bin/env bash
# Preserve the actual argv (including any response file) without changing it.
set -u
log=$1
shift
compiler=$1
shift
printf -v command '%q ' "$compiler" "$@"
printf '%s\n' "$command" >> "$log"
"$compiler" "$@"
status=$?
if ((status != 0)); then
    printf 'CLANG EXIT %d: %s\n' "$status" "$command" >&2
    for argument in "$@"; do
        if [[ $argument == @* && -f ${argument:1} ]]; then
            printf 'CLANG RESPONSE FILE %q:\n' "${argument:1}" >&2
            cat "${argument:1}" >&2
        fi
    done
fi
exit "$status"
