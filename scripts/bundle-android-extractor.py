import argparse
import hashlib
from pathlib import Path
from zipfile import ZIP_DEFLATED, ZipFile

WHEELS = {
    "yt_dlp-2026.12.12-py3-none-any.whl": "76b13e5485f34841bf10807be1103bb9d8e0551c0aef9aedbfd0e8eb69d9d974",
    "yt_dlp_ejs-0.9.0-py3-none-any.whl": "26645e3c6ef8cf9fe1ecd99fbbc56c4e2571ee00d0e405bf042b8ceeed55659b",
}

parser = argparse.ArgumentParser()
parser.add_argument("wheelhouse", type=Path)
parser.add_argument("output", type=Path)
args = parser.parse_args()

for name, digest in WHEELS.items():
    if hashlib.sha256((args.wheelhouse / name).read_bytes()).hexdigest() != digest:
        raise SystemExit(f"Unexpected package checksum: {name}")

args.output.parent.mkdir(parents=True, exist_ok=True)
with ZipFile(args.output, "w", compression=ZIP_DEFLATED) as bundle:
    bundle.writestr("__main__.py", "from yt_dlp import main\nmain()\n")
    for name in WHEELS:
        with ZipFile(args.wheelhouse / name) as wheel:
            for entry in wheel.infolist():
                if not entry.is_dir():
                    bundle.writestr(entry.filename, wheel.read(entry))
