#!/bin/bash
# Replace only the derived maps while the game is closed.
set -euo pipefail
cd "$(dirname "$0")/../../.."
ROOT=$PWD
if pgrep -x killer >/dev/null || lsof -nP -iTCP:7777 -sTCP:LISTEN >/dev/null; then
  echo 'Закрий гру і дочекайся зупинки сервера.' >&2
  exit 1
fi
cd lineage-rust
mkdir -p target/seasons
python3 ../repo/tools/seasons/zones.py > target/seasons/zones
./build.sh build --release -p killer-render --example freeze
data="$ROOT/repo/server/game/data"
staging=$(mktemp -d "$data/icegeo.next.XXXXXX")
target/release/examples/freeze "$ROOT/repo" "$staging" target/seasons/zones
cd ../repo
tools/jdk-27/bin/java -cp 'server/libs/*' tools/seasons/IceCheck.java "$staging"
python3 tools/seasons/world.py manifest "$staging"
if pgrep -x killer >/dev/null || lsof -nP -iTCP:7777 -sTCP:LISTEN >/dev/null; then
  echo "Гра вже запущена. Перевірені карти залишились у $staging" >&2
  exit 1
fi
old=
if [[ -d "$data/icegeo" ]]; then
  old=$(mktemp -d "$data/icegeo.previous.XXXXXX")
  mv "$data/icegeo" "$old/icegeo"
  echo "Попередні зимові карти у $old"
fi
if ! mv "$staging" "$data/icegeo"; then
  if [[ -n "${old:-}" && ! -e "$data/icegeo" ]]; then
    mv "$old/icegeo" "$data/icegeo"
  fi
  exit 1
fi
