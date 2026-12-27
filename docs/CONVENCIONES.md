# Convenciones — mods desacoplados en un solo repo

Este repo probará varios mods. Para que ninguno se estorbe con otro:

## Estructura

```
.
├── README.md                    # índice de mods y estado
├── docs/CONVENCIONES.md         # este archivo
├── scripts/                     # utilidades GENÉRICAS compartidas (sin lógica de un mod)
│   └── verify-jar.py
├── mods/
│   └── <mod-id>/
│       ├── README.md            # qué se parchea, por qué, cómo verificar
│       ├── upstream.txt         # repo/ref/commit fijados + versiones (mc/java/loader)
│       └── patch/
│           └── 001-*.patch      # parches numerados, se aplican en orden
└── .github/workflows/
    └── build-<mod-id>.yml       # UN workflow independiente por mod
```

## Reglas

1. **Un mod = una carpeta** `mods/<mod-id>/`. Todo lo de ese mod vive ahí.
   El código del mod NO se copia entero al repo: se clona su upstream en CI
   desde el commit fijado en `upstream.txt`.
2. **Un mod = un workflow** `.github/workflows/build-<mod-id>.yml`, independiente:
   - `on.push.paths` solo con su carpeta, su propio workflow y los scripts que use.
   - `concurrency.group` propio.
   - Caché de Gradle propia (prefijo `gradle-<mod-id>-`).
   - Artifact propio (`<mod-id>-<descripción>`).
   - **Prohibido** que un workflow necesite el artifact/salida de otro workflow
     (de otro mod). Dentro del workflow de UN mod sí pueden encadenarse jobs
     (`build` → `test` con `needs:` y artifact de la misma corrida): es una
     sola unidad desacoplada del resto.
     Si una prueba necesita otro mod, se descarga de su fuente fijada
     (URL/versión anotadas en la carpeta del mod que prueba).
3. **Parches numerados y documentados:** `001-*.patch`, `002-*.patch`… se aplican
   en orden con `git apply`. El README del mod explica cada uno.
4. **Upstream fijado por commit** en `upstream.txt` (formato `clave=valor`:
   `repo`, `ref`, `commit`, `minecraft`, `java`, `loader`). Subir de versión =
   commit explícito y revisable, nunca "último main flotante" silencioso.
5. **Scripts compartidos = solo genéricos.** Nada de lógica de un mod concreto
   en `scripts/`; lo específico va en el workflow del mod o en un script dentro
   de su carpeta.
6. **Verificación mínima por mod:** compila en CI + al menos una comprobación
   automática del jar (`scripts/verify-jar.py` u otra en su carpeta).
   Las pruebas de arranque (servidor/cliente) van como jobs `test-*`/`smoke-*`
   dentro del workflow del mod (o en su propio `test-<mod-id>.yml` si crecen),
   siempre en instancias/servidores aislados de CI — nunca sobre packs reales.
7. **Nada de binarios compilables en el repo:** `build/`, `*.jar`, `.gradle/`
   y `run/` están en `.gitignore`. Los jars viven solo como artifacts de CI.

## Agregar un mod nuevo

1. Crear `mods/<mod-id>/` con `README.md`, `upstream.txt` y `patch/` según arriba.
2. Crear `.github/workflows/build-<mod-id>.yml` copiando uno existente y
   cambiando: nombre, `paths`, `concurrency.group`, prefijo de caché,
   `WORK_DIR`, verificaciones y nombre de artifact.
3. Agregar la fila del mod en la tabla del `README.md` raíz.
4. Commit + push: solo correrá el workflow de ese mod.
