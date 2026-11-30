#!/usr/bin/env bash
set -euo pipefail
DEST=/opt/backups/nuanyu
STAMP=$(date +%Y%m%d-%H%M%S)
mkdir -p "$DEST"
sqlite3 /opt/nuanyu-store/data/store.db ".backup '$DEST/store-$STAMP.db'"
tar czf "$DEST/minio-$STAMP.tar.gz" -C /opt/nuanyu-minio data
tar czf "$DEST/clamav-$STAMP.tar.gz" -C /opt/nuanyu-clamav .
tar czf "$DEST/services-$STAMP.tar.gz" -C /opt/nuanyu-services --exclude=".trivy-cache" --exclude="*/models" --exclude="*/torch" --exclude="*/output" . 2>/dev/null || true
find "$DEST" -type f -mtime +7 -delete
echo "[backup] $STAMP done: $(du -sh "$DEST" | cut -f1)"
