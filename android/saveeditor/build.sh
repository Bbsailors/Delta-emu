#!/usr/bin/env bash
# Builds the Deltarune save editor (Tenna Editor with the patches in this folder) into
# app/src/main/assets/saveeditor. Only needed when the editor is updated: the built files are
# committed, so the normal Gradle build doesn't need bun.
#
#   ./saveeditor/build.sh                 uses `bun` from PATH
#   BUN=/path/to/bun ./saveeditor/build.sh
set -euo pipefail

TENNA_REPO="https://github.com/tennaproject/tenna-editor"
TENNA_COMMIT="efb4566067a06dfd73416d596c5a8b52b2641812"

here="$(cd "$(dirname "$0")" && pwd)"
out="$here/../app/src/main/assets/saveeditor"
bun="${BUN:-bun}"
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT

git clone --quiet "$TENNA_REPO" "$work/tenna"
cd "$work/tenna"
git checkout --quiet "$TENNA_COMMIT"
git apply "$here"/*.patch

# The build scripts call `bunx`, which is just bun itself
mkdir -p "$work/bin"
ln -s "$(command -v "$bun")" "$work/bin/bun"
ln -s "$(command -v "$bun")" "$work/bin/bunx"
export PATH="$work/bin:$PATH"

bun install --frozen-lockfile
bun run build

# Web-only files (PWA, SEO) and the Tenna Editor branding, which may not be redistributed
cd dist
rm -rf fonts sw.js workbox-*.js manifest.webmanifest _headers robots.txt sitemap.xml \
  logo.svg tenna.svg meta-banner.png favicon.ico favicon-96x96.png apple-touch-icon-180x180.png \
  pwa-*.png maskable-icon-512x512.png
cp ../LICENSE LICENSE.txt
python3 - index.html <<'EOF'
import re, sys
path = sys.argv[1]
html = open(path, encoding="utf-8").read()
# Links to the files removed above, and the page title
html = re.sub(r'\s*<link\b[^>]*?href="/(?:fonts/|tenna\.svg|favicon|apple-touch|sitemap|manifest)[^>]*>', "", html, flags=re.S)
html = re.sub(r"<title>.*?</title>", "<title>Kayıt Düzenleyici</title>", html, flags=re.S)
open(path, "w", encoding="utf-8").write(html)
EOF

rm -rf "$out"
mkdir -p "$out"
cp -r . "$out"
echo "Save editor built into $out ($(du -sh "$out" | cut -f1))"
