#!/usr/bin/env python3
"""Verifica el jar de RadioTowers compilado en CI.

Comprueba:
- Que existe un jar de radiotowers en el directorio indicado (sin sources).
- Que contiene el motor LavaPlayer propio (LavaPlayerBackend) y el pipeline intacto.
- Que META-INF/jarjar/metadata.json declara embebidos lavaplayer y youtube v2.

Uso: python3 verify-lava-jar.py --jar-dir <directorio con jars>
"""
import argparse
import glob
import json
import os
import sys
import zipfile

REQUIRED_ENTRIES = [
    "com/radiotowers/audio/LavaPlayerBackend.class",
    "com/radiotowers/audio/AudioStreamManager.class",
    "com/radiotowers/audio/AudioTargetValidator$SourceKind.class",
]
REQUIRED_ARTIFACTS = {"lavaplayer", "v2"}


def main() -> int:
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument("--jar-dir", required=True)
    args = ap.parse_args()

    jars = sorted(
        j for j in glob.glob(os.path.join(args.jar_dir, "*.jar"))
        if "sources" not in os.path.basename(j)
    )
    if not jars:
        print(f"FAIL: sin jars en {args.jar_dir}")
        return 2

    failures = []
    for jar in jars:
        name = os.path.basename(jar)
        print(f"== {name} ({os.path.getsize(jar)} bytes)")
        with zipfile.ZipFile(jar) as z:
            names = set(z.namelist())
            for entry in REQUIRED_ENTRIES:
                if entry in names:
                    print(f"   OK contiene {entry}")
                else:
                    failures.append(f"{name}: falta {entry}")
                    print(f"   FAIL falta {entry}")
            meta_name = "META-INF/jarjar/metadata.json"
            if meta_name not in names:
                failures.append(f"{name}: falta {meta_name} (Jar-in-Jar)")
                print(f"   FAIL falta {meta_name}")
            else:
                meta = json.loads(z.read(meta_name))
                arts = {
                    e.get("identifier", {}).get("artifact")
                    for e in meta.get("jars", [])
                }
                print(f"   jar-in-jar declarados: {sorted(a for a in arts if a)}")
                for art in sorted(REQUIRED_ARTIFACTS):
                    if art in arts:
                        print(f"   OK embebe {art}")
                    else:
                        failures.append(f"{name}: no embebe {art}")
                        print(f"   FAIL no embebe {art}")

    if failures:
        print("FAIL:")
        for f in failures:
            print(f"  - {f}")
        return 1
    print("OK: jar de RadioTowers verificado")
    return 0


if __name__ == "__main__":
    sys.exit(main())
