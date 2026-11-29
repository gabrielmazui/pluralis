#!/usr/bin/env bash
set -euo pipefail
umask 077

: "${BACKUP_AGE_RECIPIENT:?Configure BACKUP_AGE_RECIPIENT com a chave pública do age}"
age --encrypt --recipient "$BACKUP_AGE_RECIPIENT" </dev/null >/dev/null

staging=
trap 'if [[ -n "$staging" ]]; then rm -rf -- "$staging"; fi' EXIT
trap 'exit 143' TERM
trap 'exit 130' INT

create_backup() {
    staging=$(mktemp -d /backups/.partial.XXXXXXXX) || return 1

    if pg_dump --format=custom | age --encrypt --recipient "$BACKUP_AGE_RECIPIENT" > "$staging/postgres.dump.age" &&
        tar -C /uploads -czf - . | age --encrypt --recipient "$BACKUP_AGE_RECIPIENT" > "$staging/uploads.tar.gz.age" &&
        mv -T -- "$staging" "$1"; then
        staging=
        return 0
    fi

    rm -rf -- "$staging"
    staging=
    return 1
}

prune_backups() {
    local backup
    local -a completed=()
    for backup in /backups/[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9]; do
        if [[ -d "$backup" && ! -L "$backup" &&
            -f "$backup/postgres.dump.age" && -f "$backup/uploads.tar.gz.age" ]]; then
            completed+=("$backup")
        fi
    done

    while (( ${#completed[@]} > 7 )); do
        rm -rf -- "${completed[0]}" || return 1
        completed=("${completed[@]:1}")
    done
}

export LC_ALL=C
while true; do
    day=$(date -u +%F)
    destination="/backups/$day"
    if [[ ! -d "$destination" ]]; then
        if ! create_backup "$destination"; then
            echo "Backup de $day falhou. Nova tentativa em 5 minutos." >&2
            sleep 300
            continue
        fi
        echo "Backup concluído em $destination (data UTC)."
    fi
    if ! prune_backups; then
        echo "Não foi possível remover os backups antigos. Nova tentativa em 5 minutos." >&2
        sleep 300
        continue
    fi

    # Wait until the date changes, including when a backup crosses midnight.
    now=$(date -u +%s)
    next=$(date -u -d "$day + 1 day" +%s)
    if (( next > now )); then
        sleep "$((next - now))" &
        wait "$!"
    fi
done
