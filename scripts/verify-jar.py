#!/usr/bin/env python3
"""Verificación genérica de jars compilados (script compartido del repo).

Reutilizable por cualquier workflow de mod: busca jars en un directorio
(excluye *-sources.jar) y falla si encuentra entradas o dependencias
jar-in-jar prohibidas. Sin lógica específica de ningún mod.

Ejemplos:
  python3 scripts/verify-jar.py --jar-dir build/src-ars-nouveau/build/libs \
      --forbid-entry-substring lambdynamiclights-api \
      --forbid-metadata-artifact lambdynamiclights-api
"""

import argparse
import glob
import json
import os
import sys
import zipfile


def main() -> int:
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument("--jar-dir", required=True, help="Directorio con los jars a verificar")
    ap.add_argument("--forbid-entry-substring", action="append", default=[],
                    help="Falla si alguna entrada del jar contiene este texto (repetible)")
    ap.add_argument("--forbid-metadata-artifact", action="append", default=[],
                    help="Falla si META-INF/jarjar/metadata.json declara este artefacto (repetible)")
    args = ap.parse_args()

    jars = sorted(
        j for j in glob.glob(os.path.join(args.jar_dir, "*.jar"))
        if "-sources" not in os.path.basename(j)
    )
    if not jars:
        print(f"FAIL: sin jars que verificar en {args.jar_dir} (¿falló la compilación?)")
        return 2

    failures = []
    for jar in jars:
        name = os.path.basename(jar)
        size = os.path.getsize(jar)
        print(f"== {name} ({size} bytes)")
        with zipfile.ZipFile(jar) as z:
            names = z.namelist()
            for needle in args.forbid_entry_substring:
                hits = [n for n in names if needle in n]
                if hits:
                    failures.append(f"{name}: entradas prohibidas '{needle}': {hits[:5]}")
                    print(f"   FAIL entradas '{needle}': {hits[:5]}")
                else:
                    print(f"   OK sin entradas '{needle}'")
            if args.forbid_metadata_artifact:
                arts = []
                if "META-INF/jarjar/metadata.json" in names:
                    meta = json.loads(z.read("META-INF/jarjar/metadata.json"))
                    arts = [e.get("identifier", {}).get("artifact") for e in meta.get("jars", [])]
                print(f"   jar-in-jar declarados: {arts}")
                for art in args.forbid_metadata_artifact:
                    if art in arts:
                        failures.append(f"{name}: metadata jar-in-jar incluye '{art}'")
                        print(f"   FAIL metadata incluye '{art}'")

    if failures:
        print("\nRESULTADO: FAIL")
        for f in failures:
            print(" -", f)
        return 1
    print("\nRESULTADO: OK")
    return 0


if __name__ == "__main__":
    sys.exit(main())
