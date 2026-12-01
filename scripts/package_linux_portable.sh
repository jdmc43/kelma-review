#!/usr/bin/env bash
# The Linux portable package: the app image (bin/KelmaReview, lib/, runtime)
# as one folder in a tar.gz, run from wherever it is extracted. It updates by
# downloading the next tar.gz (the app offers it).
#
# Usage: scripts/package_linux_portable.sh <output .tar.gz>
set -euo pipefail
output="$1"
image="desktopApp/build/compose/binaries/main/app/KelmaReview"
test -x "$image/bin/KelmaReview"
mkdir -p "$(dirname "$output")"
tar -C "$(dirname "$image")" --owner=0 --group=0 -czf "$output" "$(basename "$image")"
echo "portable: $output ($(du -h "$output" | cut -f1))"
