# Mods — pruebas y parches desacoplados (CI)

Mono-repo de **pruebas aisladas** por mod: cada mod tiene su carpeta, sus
parches y su propio workflow de GitHub Actions, sin dependencias entre sí.
Aquí **no** vive ningún pack jugable; los jars resultantes se prueban siempre
en instancias aparte, con backup.

Convenciones completas: [`docs/CONVENCIONES.md`](docs/CONVENCIONES.md).

## Mods

| Mod | Carpeta | Workflow | Estado |
|---|---|---|---|
| Ars Nouveau (1.21.1) | [`mods/ars-nouveau/`](mods/ars-nouveau/) | `build-ars-nouveau.yml` (jobs build → smoke-server) | ✅ Compila en CI, el jar ya no embebe el API y el smoke test en matriz (`con-ldl` / `sin-ldl`) levanta el servidor dedicado hasta `Done` en ambas variantes ([corrida 52157703728](https://github.com/omarPVP123131/Mods-1.20.1/actions/runs/52157703728)). Las dependencias de LDL van como `type="optional"`, así que el mod también arranca en packs sin LDL (p. ej. con SDL), usando su luz propia. Probado en cliente real con el pack del autor (SDL, sin LDL): arranca, entra al mundo y cierra limpio. Pendiente solo la revisión visual de la luz. |

## Cómo funciona cada workflow

1. Clona el upstream del mod fijado por commit (`mods/<mod>/upstream.txt`).
2. Aplica los parches de `mods/<mod>/patch/` en orden.
3. Compila con Gradle (Java 21).
4. Verifica el jar con `scripts/verify-jar.py`.
5. Sube el jar como artifact de la corrida (pestaña Actions → corrida → Artifacts).

Los workflows solo se disparan con cambios en la carpeta de su mod
(o a mano con `workflow_dispatch`), así que agregar mods nuevos no rompe
los que ya funcionan. Ver [`docs/CONVENCIONES.md`](docs/CONVENCIONES.md).
