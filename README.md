# CI de prueba — Ars × Sable Dynamic Lights (1.21.1)

Repo de pruebas aislado. **No es un modpack**: aquí solo se compila y se verifica
el parche de Ars Nouveau que deja de empaquetar el API de LambDynamicLights
(el duplicado de módulo que crashea junto a Sodium/Lamb Dynamic Lights).

## Qué hace el workflow `build-ars.yml`

1. Clona `baileyholl/Ars-Nouveau@main` (1.21.1, NeoForge).
2. Aplica `patch/ars-1.21.1-lights-sable.patch`:
   - fuera el `jarJar` de `lambdynamiclights-api` (queda `compileOnly`),
   - API de compilación 4.5.1 → 4.8.12,
   - dependencias opcionales en `neoforge.mods.toml`,
   - `LightManager` sin tipos del API (bandera `ldlLoaded`) y adaptador
     `LdlFadeLightBehavior`.
3. Compila con `./gradlew build` (Java 21) en el runner de GitHub.
4. Verifica que el jar resultante **no** contiene `lambdynamiclights-api`.
5. Sube el jar como artifact descargable de la corrida.

## Después de que compile

El jar del artifact se prueba en una instancia **aparte** del juego (nunca sobre
el pack real de 195 mods): NeoForge 1.21.1 + Create + Sable + fr0nick
Sable Dynamic Lights + LambDynamicLights + el Ars del artifact. Si ahí también
hay que probar convivencia con Iron's Spells 3.16.3, se agrega como paso extra.

## Archivos

- `patch/ars-1.21.1-lights-sable.patch` — parche contra Ars `main`.
- `.github/workflows/build-ars.yml` — compilación + verificación en CI.
