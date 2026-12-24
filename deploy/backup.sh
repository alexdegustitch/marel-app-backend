#!/usr/bin/env bash
# Database and image backup.
#   /opt/marel/backup.sh            -> label "nightly" (cron)
#   /opt/marel/backup.sh pre-deploy -> called by deploy.sh before each deploy
#
# Output: /opt/marel/backups/marel_app-<timestamp>-<label>.dump  (pg_dump -Fc)
# plus a .sha256. The nightly run also brings backups/images/ up to date: one
# copy of every image the database refers to, under its storage key.
# If RCLONE_REMOTE is set in .env, every dump is also copied offsite.
#
# Retention on this disk: nightly 14 days, pre-deploy 30 days, an image 35 days
# after the database last referred to it - longer than any dump kept here.
# Offsite retention is governed by the bucket (see deploy/README.md).
#
# A failed image copy never stops the dump: it prints lines starting with !!!
# and makes the script exit 1 once everything else is done.

set -euo pipefail
cd /opt/marel

LABEL="${1:-nightly}"
STAMP="$(date +%F-%H%M%S)"
FILE="backups/marel_app-${STAMP}-${LABEL}.dump"

env_value() { grep -E "^$1=" .env 2>/dev/null | cut -d= -f2- || true; }

# Images live where the app keeps them: the R2 bucket in production, uploads/
# with local storage. The source is only ever READ (rclone copy, never sync/move).
# Called from an `if`, where `set -e` is off - hence the explicit `|| return 1`.
backup_images() {
    local source="uploads" keys key missing=0
    if [[ "$(env_value APP_STORAGE_TYPE)" == "r2" ]]; then
        source="r2:$(env_value R2_BUCKET)"
    fi

    keys="$(docker compose exec -T db psql -U marel -d marel_app -At \
        -c 'select storage_key from files' </dev/null)" || return 1
    if [[ -z "${keys}" ]]; then
        echo "==> Images: the files table is empty, nothing to copy."
        return 0
    fi

    echo "==> Images: ${source} -> backups/images"
    mkdir -p backups/images
    # A key is a random UUID and its content never changes, so --immutable
    # reports a differing file instead of overwriting the good copy with it.
    rclone copy --checksum --immutable --files-from-raw - \
        "${source}" backups/images <<< "${keys}" || return 1

    # rclone does not fail on a listed file the source lacks, so check each one.
    # The touch dates a copy by the last night the database referred to it.
    while IFS= read -r key; do
        if [[ -f "backups/images/${key}" ]]; then
            touch "backups/images/${key}" || return 1
        else
            echo "!!! No copy of image ${key}"
            missing=$((missing + 1))
        fi
    done <<< "${keys}"
    [[ "${missing}" -eq 0 ]] || return 1

    find backups/images -type f -mtime +35 -delete || return 1
    echo "==> Images: $(wc -l <<< "${keys}") in the database, all copied ($(du -sh backups/images | cut -f1))"
}

mkdir -p backups

echo "==> pg_dump -> ${FILE}"
docker compose exec -T db pg_dump -U marel -Fc marel_app > "${FILE}"
(cd backups && sha256sum "$(basename "${FILE}")" > "$(basename "${FILE}").sha256")

# Offsite copy (Cloudflare R2 or any rclone remote), if configured in .env.
RCLONE_REMOTE="$(env_value RCLONE_REMOTE)"
if [[ -n "${RCLONE_REMOTE}" ]] && command -v rclone >/dev/null; then
    echo "==> Offsite copy -> ${RCLONE_REMOTE}"
    rclone copy "${FILE}" "${RCLONE_REMOTE}"
    rclone copy "${FILE}.sha256" "${RCLONE_REMOTE}"
else
    echo "==> No RCLONE_REMOTE configured - dump stays on this disk only."
fi

# Nightly only: a deploy does not touch images and should not wait for them.
IMAGES_OK=1
if [[ "${LABEL}" == "nightly" ]] && ! backup_images; then
    IMAGES_OK=0
fi

# Local retention.
find backups -name '*-nightly.dump*' -mtime +14 -delete
find backups -name '*-pre-deploy.dump*' -mtime +30 -delete
find backups -name 'uploads-*.tgz' -mtime +35 -delete   # left by an older version of this script

echo "==> Done: $(du -h "${FILE}" | cut -f1)"

if [[ "${IMAGES_OK}" -eq 0 ]]; then
    echo "!!! IMAGE BACKUP FAILED - the database dump above is fine, the images are not."
    exit 1
fi
