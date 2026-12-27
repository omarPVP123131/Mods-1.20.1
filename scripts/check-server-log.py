#!/usr/bin/env python3
"""Clasifica el log de un servidor dedicado de prueba.

Uso: python3 scripts/check-server-log.py --log server-test/server.log

Criterio:
- FAIL si aparece ResolutionException (bug de módulos duplicados: el objetivo
  de estas pruebas), aunque el log tenga otros marcadores.
- PASS si el servidor llegó a 'Done (' (arrancó completo con el combo).
- FAIL en cualquier otro caso (con el tail del log en el resumen y en
  anotaciones ::error::).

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

    markers = ["Reloading ResourceManager", "Starting minecraft server version"]
    found_early = next((m for m in markers if m in text), None)
    done = "Done (" in text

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
    elif done:
        verdict = "PASS — el servidor llegó a Done con el combo completo"
        summary.append("### ✅ PASS — servidor listo (Done) con el combo completo")
        code = 0
    else:
        verdict = "FAIL — el servidor no llegó a Done"
        summary.append("### ❌ FAIL — el servidor no llegó a Done")
        if found_early:
            summary.append(f"Marcador temprano presente: `{found_early}` (la resolución de módulos pasó, pero el arranque no terminó).")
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
