#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
python3 scripts/check-publication.py
tasks=(--no-daemon --max-workers=2 testDebugUnitTest lintDebug lintRelease assembleDebug assembleDebugAndroidTest assemblePreview bundleRelease :benchmark:assembleBenchmark :benchmark:assembleProfileGen)
gate=$(command -v agent-resource || true)
if [[ -z "$gate" && -x "${HOME}/.local/bin/agent-resource" ]]; then
  gate="${HOME}/.local/bin/agent-resource"
fi
if [[ -n "$gate" ]]; then
  exec "$gate" run --label "Prompix Android verification" -- ./gradlew "${tasks[@]}"
fi
exec ./gradlew "${tasks[@]}"
