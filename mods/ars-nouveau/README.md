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
