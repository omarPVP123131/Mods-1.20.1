#!/usr/bin/env python3
"""Clasifica el log de un servidor dedicado de prueba.

Uso: python3 scripts/check-server-log.py --log server-test/server.log

Criterio (pensado para combos con mods de cliente en un servidor headless):
- FAIL si aparece ResolutionException (bug de módulos duplicados: el objetivo
  de estas pruebas).
- PASS si el arranque supera la carga de mods: marcador 'Done (',
  'Reloading ResourceManager' o 'Starting minecraft server version'.
- FAIL en cualquier otro caso (con el tail del log en el resumen).

Escribe un resumen en $GITHUB_STEP_SUMMARY si está definido.
"""

import argparse
import os
import sys


def err(msg: str) -> None:
    """Emite una anotación ::error:: visible en la página de la corrida."""
    esc = msg.replace("%", "%25").replace("\r", "%0D").replace("\n", "%0A")
    esc = esc[:500]
    print(f"::error::{esc}")


def clip(lines, n):
    return [l.strip()[:300] for l in lines[:n] if l.strip()]

def main() -> int:
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument("--log", required=True)
    args = ap.parse_args()

    if not os.path.exists(args.log):
        print(f"FAIL: no existe el log {args.log}")
        err(f"FAIL: no existe el log del servidor ({args.log}); el arranque nunca ocurrió")
        return 1
    text = open(args.log, encoding="utf-8", errors="replace").read()
    lines = text.splitlines()

    summary = []
    code = 1
    verdict = "FAIL"

    resolution_hits = [l for l in lines if "ResolutionException" in l]
    split_hits = [l for l in lines if "export package dev.lambdaurora" in l]

    markers = ["Done (", "Reloading ResourceManager", "Starting minecraft server version"]
    found_marker = next((m for m in markers if m in text), None)

    if resolution_hits or split_hits:
        verdict = "FAIL — resolución de módulos (ResolutionException)"
        summary.append("### ❌ FAIL — resolución de módulos")
        summary.append("Se detectó el crash de módulos duplicados:")
        summary.append("```")
        summary.extend((resolution_hits + split_hits)[:10])
        summary.append("```")
        for l in clip(resolution_hits + split_hits, 5):
            err(f"ResolutionException/split package: {l}")
        code = 1
    elif found_marker:
        verdict = f"PASS — el arranque superó la carga de mods (marcador: {found_marker})"
        summary.append(f"### ✅ PASS — arranque OK (marcador: `{found_marker}`)")
        if "Done (" not in text:
            summary.append(
                "La resolución de módulos y la carga pasaron, pero el servidor "
                "dedicado no llegó a `Done` (normal si hay mods de cliente en el "
                "combo). Revisa el log completo en el artifact `ars-nouveau-server-log`."
            )
        code = 0
    else:
        verdict = "FAIL — sin marcadores de arranque"
        summary.append("### ❌ FAIL — sin marcadores de arranque")
        summary.append("Últimas líneas del log:")
        summary.append("```")
        summary.extend(lines[-60:])
        summary.append("```")
        interesting = [l for l in lines if ("ERROR" in l or "Exception" in l or "FATAL" in l)]
        for l in clip(interesting[-5:], 5):
            err(f"Log: {l}")
        for l in clip(lines[-8:], 8):
            err(f"Tail: {l}")
        code = 1

    print(verdict)
    step_summary = os.environ.get("GITHUB_STEP_SUMMARY")
    if step_summary:
        with open(step_summary, "a", encoding="utf-8") as f:
            f.write("\n".join(summary) + "\n")
    return code


if __name__ == "__main__":
    sys.exit(main())
