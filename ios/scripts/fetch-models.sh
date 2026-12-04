#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
ARCHIVE="sherpa-onnx-streaming-t-one-russian-2025-09-08.tar.bz2"
URL="https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/$ARCHIVE"
SHA256="b9c907450e99a6e5049e279bf18368a17db0bdc5e63b7fa978943138debbe3ae"
DEST="$ROOT/ios/NeuroStenographer/Resources/Models/T-one"
TEMP="$(mktemp -d)"
trap 'rm -rf "$TEMP"' EXIT

curl -fL --retry 3 "$URL" -o "$TEMP/$ARCHIVE"
ACTUAL="$(shasum -a 256 "$TEMP/$ARCHIVE" | cut -d' ' -f1)"
if [[ "$ACTUAL" != "$SHA256" ]]; then
    echo "SHA-256 mismatch for $ARCHIVE" >&2
    exit 1
fi

mkdir -p "$TEMP/unpacked"
tar -xjf "$TEMP/$ARCHIVE" -C "$TEMP/unpacked" --strip-components=1 \
    sherpa-onnx-streaming-t-one-russian-2025-09-08/model.onnx \
    sherpa-onnx-streaming-t-one-russian-2025-09-08/tokens.txt \
    sherpa-onnx-streaming-t-one-russian-2025-09-08/LICENSE
mkdir -p "$(dirname "$DEST")"
rm -rf "$DEST"
mv "$TEMP/unpacked" "$DEST"
printf '%s\n' "$SHA256" >"$DEST/.sha256"
echo "Installed verified T-one model in $DEST"
