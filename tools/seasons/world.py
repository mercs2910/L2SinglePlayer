"""Choose one world at server startup. Clients only read the active GeoDataPath."""
import hashlib
import json
import os
from pathlib import Path
import re
import stat
import sys
import tempfile

ROOT = Path(__file__).resolve().parents[2]
GAME = ROOT / "server/game"
PROFILE = ROOT.parent / "lineage-rust/home/Library/Application Support/killer/lineage-v.json"
PATH = re.compile(rb"(?m)^[ \t]*GeoDataPath[ \t]*=[ \t]*([^\r\n]*?)[ \t]*\r?$")
FOLDERS = {"summer": b"./data/geodata/", "winter": b"./data/icegeo/"}


def requested(profile):
    if not profile.exists():
        return "summer"
    try:
        settings = json.loads(profile.read_text(encoding="utf-8"))
    except ValueError:
        # Let the game restore its preferences without switching the map.
        return None
    appearance = settings.get("appearance", {}) if isinstance(settings, dict) else None
    if not isinstance(appearance, dict) or not isinstance(appearance.get("winter", False), bool):
        return None
    return "winter" if appearance.get("winter") else "summer"


def active(config):
    matches = list(PATH.finditer(config))
    if len(matches) != 1:
        raise ValueError("Потрібен один параметр GeoDataPath у GeoEngine.ini")
    match = matches[0]
    for season, folder in FOLDERS.items():
        if match[1].rstrip(b"/") == folder.rstrip(b"/"):
            return season, match
    raise ValueError("Нестандартний GeoDataPath. Залишаю його без змін.")


def digest(path):
    h = hashlib.sha256()
    with path.open("rb") as src:
        for block in iter(lambda: src.read(1024 * 1024), b""):
            h.update(block)
    return h.hexdigest()


def inventory(data, ice):
    # One manifest binds the client spans to the exact winter regions
    # validated by the server reader. Never ship a partial set.
    regions = sorted(p.name for p in (data / "geodata").glob("*.l2j"))
    if not regions or regions != sorted(p.name for p in ice.glob("*.l2j")):
        raise ValueError("Зимові карти не відповідають набору регіонів сервера")
    spans = (ice / "ice.bin").stat().st_size
    if not spans or spans % 6:
        raise ValueError("Пошкоджена карта льоду ice.bin")
    files = {}
    for name in regions + ["ice.bin"]:
        path = ice / name
        if not path.stat().st_size:
            raise ValueError(f"Порожня карта {name}")
        files[name] = digest(path)
    return files


def check_map(data, *, full):
    ice = data / "icegeo"
    expected = json.loads((ice / "manifest.json").read_text())
    if not isinstance(expected, dict):
        raise ValueError("Пошкоджено список зимових карт")
    if full:
        if expected != inventory(data, ice):
            raise ValueError("Зимові карти змінилися. Перебудуй icegeo через tools/seasons/bake.sh")
    elif expected.get("ice.bin") != digest(ice / "ice.bin"):
        raise ValueError("Карта льоду клієнта не збігається з картою сервера")


def resolve(game, selection=None):
    config = game / "config/GeoEngine.ini"
    original = config.read_bytes()
    current, match = active(original)
    mode = selection or current
    if mode == "winter":
        check_map(game / "data", full=selection is not None)
    if mode != current:
        # Preserve unrelated options, comments, line endings and permissions.
        replacement = original[:match.start(1)] + FOLDERS[mode] + original[match.end(1):]
        with tempfile.NamedTemporaryFile(dir=config.parent, delete=False) as dest:
            temp = Path(dest.name)
            try:
                dest.write(replacement)
                dest.flush()
                temp.chmod(stat.S_IMODE(config.stat().st_mode))
                if config.read_bytes() != original:
                    raise ValueError("GeoEngine.ini змінено під час запуску")
                os.replace(temp, config)
            finally:
                temp.unlink(missing_ok=True)
    return mode


def main(args):
    if args == ["current"]:
        print(resolve(GAME))
    elif args in (["prepare"], ["prepare", "summer"], ["prepare", "winter"]):
        choice = args[1] if len(args) == 2 else requested(PROFILE)
        if choice is None:
            print("Aden · Не вдалося прочитати вибір сезону. Зберігаю поточний.", file=sys.stderr)
            choice, _ = active((GAME / "config/GeoEngine.ini").read_bytes())
        print(resolve(GAME, choice))
    elif len(args) == 2 and args[0] == "manifest":
        ice = Path(args[1])
        files = inventory(GAME / "data", ice)
        (ice / "manifest.json").write_text(json.dumps(files, indent=2) + "\n")
    else:
        raise ValueError("world.py current | prepare [summer|winter] | manifest <dir>")


if __name__ == "__main__":
    try:
        main(sys.argv[1:])
    except (OSError, ValueError) as exc:
        sys.exit(f"Aden · Сезони · {exc}")
