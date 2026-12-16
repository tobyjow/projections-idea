#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
repo=githubnext/projections
tag=v0.7.0
asset=gh-projections-darwin-arm64
mkdir -p build
scratch=$(mktemp -d "$PWD/build/upstream.XXXXXX")
trap 'rm -rf "$scratch"' EXIT
gh release download "$tag" -R "$repo" -D "$scratch" -p "$asset" -p "$asset.sha256" -p "$asset.sigstore.json"
(
  cd "$scratch"
  shasum -a 256 -c "$asset.sha256"
  gh attestation verify "$asset" --hostname github.com --repo "$repo" \
    --bundle "$asset.sigstore.json" --source-ref "refs/tags/$tag" \
    --cert-identity "https://github.com/$repo/.github/workflows/release-approval.yml@refs/tags/$tag" \
    --format json | jq -e 'length > 0 and all(.[]; .verificationResult.signature.certificate.sourceRepositoryIdentifier == "1457238537")'
)
curl --fail --silent --show-error --location "https://raw.githubusercontent.com/$repo/$tag/LICENSE" -o "$scratch/LICENSE"
mkdir -p build/upstream
install -m 755 "$scratch/$asset" "build/upstream/$asset"
install -m 644 "$scratch/LICENSE" build/upstream/LICENSE
