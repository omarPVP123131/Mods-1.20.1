# ars-nouveau — parche de iluminación (sin API embebido)

**Objetivo:** que el jar de Ars Nouveau deje de empaquetar el API de
LambDynamicLights (`lambdynamiclights-api`). Con esa copia embebida, NeoForge
revienta con `ResolutionException` (dos módulos exportan
`dev.lambdaurora.lambdynlights.api.*`) al juntar Ars con cualquier runtime de
dynamic lights que también provea el API.

**Stack pensado para este parche:** LambDynamicLights real como motor
(p. ej. vía Sable Dynamic Lights de fr0nick). El parche compila contra el API
4.8.12 y lo declara como dependencias **opcionales** en `neoforge.mods.toml`.
Sin ningún runtime de dynamic lights instalado, Ars sigue funcionando con su
motor de respaldo propio.

## Fuente (fijada por commit)

Ver `upstream.txt`: `baileyholl/Ars-Nouveau@main`, commit
`84a6e191db56b97c152712c501f430c969afbdd0` (1.21.1 / NeoForge 21.1.228 / Java 21).
Actualizar el pin = commit explícito en este repo.

## Parches (`patch/`, en orden)

| # | Archivo | Qué hace |
|---|---|---|
| 001 | `001-sin-api-embebido.patch` | Quita el `jarJar` del API de LDL en `build.gradle` (queda `compileOnly`); sube `lambdynamiclights_version` 4.5.1 → 4.8.12; dependencias opcionales `lambdynlights_api`/`lambdynlights_runtime` en `neoforge.mods.toml`; `LightManager` deja de referenciar tipos del API (bandera `ldlLoaded`); `FadeLightTimedEvent` ya no implementa `DynamicLightBehavior` y la implementación vive en el adaptador `LdlFadeLightBehavior` (solo se instancia si LDL está presente). |

## Verificación del workflow (`build-ars-nouveau.yml`)

1. Clona el upstream fijado y aplica los parches en orden.
2. `./gradlew build` (Java 21).
3. `scripts/verify-jar.py`: el jar **no** debe contener entradas
   `lambdynamiclights-api` ni declararlo en `META-INF/jarjar/metadata.json`.
4. Artifact: `ars-nouveau-parcheado` (jar listo para probar en una instancia
   aislada, nunca sobre packs reales sin backup).

## Smoke test de arranque (`smoke-server` en el mismo workflow)

Después del build, el job `smoke-server` levanta un servidor dedicado
headless en el runner con las **versiones fijadas del pack real**
(`test-server/downloads.txt`): NeoForge 21.1.247 + Create 6.0.10 + Sable 1.2.2 +
Create Aeronautics bundled 1.2.1 + Sable Dynamic Lights 2.0.1 (fr0nick) +
LambDynamicLights 4.8.12 + Iron's Spells 3.16.3 (+ irons_lib, curios 9.3.1,
geckolib 4.7.5.1 —ISS exige ≥4.7.5.1— y playeranimator 2.0.4) + el Ars
parcheado del artifact del job `build`.

Veredicto con `scripts/check-server-log.py`: **FAIL** si el log trae
`ResolutionException` (el crash original) o si el servidor no llega a
`Done`; **PASS** si el servidor dedicado arrancó completo (`Done`) con el
combo. El log completo queda como artifact `ars-nouveau-server-log`.

Nota: es un servidor *dedicated*; los mods de cliente (dynamic lights) se
incluyen para ejercitar la resolución de módulos, que es donde ocurría el
crash. La luz en pantalla solo se valida en cliente (instancia aislada local).

El job corre como **matriz** con dos variantes:

- `con-ldl`: la lista completa de `test-server/downloads.txt`.
- `sin-ldl`: la lista `test-server/downloads-sin-ldl.txt` (sin
  LambDynamicLights ni Sable Dynamic Lights) para ejercitar el fallback de
  luz propio de Ars cuando LDL no está presente — el escenario de un pack
  con SDL en vez de LDL.

Cada variante sube su log como artifact `ars-nouveau-server-log-<variante>`.
