# Mods — pruebas y parches desacoplados (CI)

Mono-repo de **pruebas aisladas** por mod: cada mod tiene su carpeta, sus
parches y su propio workflow de GitHub Actions, sin dependencias entre sí.
Aquí **no** vive ningún pack jugable; los jars resultantes se prueban siempre
en instancias aparte, con backup.

Convenciones completas: [`docs/CONVENCIONES.md`](docs/CONVENCIONES.md).

## Mods

| Mod | Carpeta | Workflow | Estado |
|---|---|---|---|
| Ars Nouveau (1.21.1) | [`mods/ars-nouveau/`](mods/ars-nouveau/) | `build-ars-nouveau.yml` (jobs build → smoke-server) | ✅ Compila en CI, el jar ya no embebe el API y el smoke test en matriz (`con-ldl` / `sin-ldl`) levanta el servidor dedicado hasta `Done` en ambas variantes ([corrida 52159279898](https://github.com/omarPVP123131/Mods-1.20.1/actions/runs/52159279898)). Las dependencias de LDL van como `type="optional"`, así que el mod también arranca en packs sin LDL (p. ej. con SDL), usando su luz propia. Probado en cliente real con el pack del autor (SDL, sin LDL): arranca, entra al mundo y cierra limpio. Traducción completa al español con el parche `002-espanol-completo.patch` (2336/2336 claves en `es_es` y `es_mx`, incluida la guía in-game). Pendiente solo la revisión visual de la luz. |
| RadioTowers (1.21.1) | [`mods/radiotowers/`](mods/radiotowers/) | `build-radiotowers.yml` (jobs build → smoke-server) | ✅ 5.2.0 con cambio 003: motor de fuentes LavaPlayer en servidor (YouTube/SoundCloud/streams → PCM → Opus/VoiceChat, con respaldo yt-dlp/FFmpeg por `audioSourceMode`). Proyecto propio versionado en `mods/radiotowers/project/` (sin upstream clonable). Compila, pasa tests y el smoke de servidor en CI ([corrida 52166855939](https://github.com/omarPVP123131/Mods-1.20.1/actions/runs/52166855939)); la reproducción real de YouTube/SoundCloud queda pendiente de prueba manual en instancia aparte. |

## Cómo funciona cada workflow

1. Clona el upstream del mod fijado por commit (`mods/<mod>/upstream.txt`).
2. Aplica los parches de `mods/<mod>/patch/` en orden.
3. Compila con Gradle (Java 21).
4. Verifica el jar con `scripts/verify-jar.py`.
5. Sube el jar como artifact de la corrida (pestaña Actions → corrida → Artifacts).

Los workflows solo se disparan con cambios en la carpeta de su mod
(o a mano con `workflow_dispatch`), así que agregar mods nuevos no rompe
los que ya funcionan. Ver [`docs/CONVENCIONES.md`](docs/CONVENCIONES.md).
