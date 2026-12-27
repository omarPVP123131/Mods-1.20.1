# RadioTowers — fuente LavaPlayer en servidor (cambio 003)

RadioTowers 5.2.0 (NeoForge 1.21.1) con un motor de fuentes web ejecutándose
**en el servidor**: YouTube, SoundCloud y streams http(s) directos se resuelven
con [LavaPlayer](https://github.com/lavalink-devs/lavaplayer) dentro del propio
jar del mod (Jar-in-Jar, sin binarios externos que descargar), el audio llega
como PCM 48 kHz y entra al pipeline que ya existía (→ Opus → Simple Voice
Chat), con ducking, alcance por antena, repetidores y energía FE intactos.

Es la ruta B de la propuesta de combinación con IAmMusicPlayer Renewed:
se rescata el *motor de fuentes* estilo LavaPlayer, pero corriendo en servidor
y alimentando la red de RadioTowers, en vez de decodificar en cada cliente.

## Por qué el proyecto viene copiado (no clonado)

RadioTowers es el mod propio del autor y su fuente vive en su Drive privado;
no hay upstream público que clonar en CI. Por eso `project/` contiene el
proyecto completo versionado (base 5.1.4 recuperada de Drive — fuentes `.java`
sueltas + recursos extraídos del jar construido 5.1.4 — con el cambio 003 ya
incluido) y el workflow [`build-radiotowers.yml`](../../.github/workflows/build-radiotowers.yml)
compila directo sobre él. Ver `upstream.txt` (procedencia y versiones fijadas).

## Cambio 003 — qué toca

| Archivo | Cambio |
|---|---|
| `audio/LavaPlayerBackend.java` *(nuevo)* | `DefaultAudioPlayerManager` con YouTube moderno (`dev.lavalink.youtube:v2`), SoundCloud y HTTP. Carga fuentes con timeout de 45 s, expone `load()` (reproduce) y `resolve()` (solo títulos/expansión de cola), y devuelve el resto de la playlist como `UpNext`. Solo se *usa* la librería pública LavaPlayer (Apache-2.0); no se porta código de IMPR (LGPL). |
| `audio/AudioStreamManager.java` | `TrackRequest` ahora lleva `SourceKind` (LOCAL/YOUTUBE/STREAM). Nueva rama `pumpLavaIfAvailable`: PCM estéreo BE → mono 960 muestras → ducking → Opus, con pausa/seek reales sobre el player de LavaPlayer (`setPaused`/`setPosition`) y cierre en `stop()`. Rama nueva `pumpStreamFfmpeg` como respaldo FFmpeg-por-URL para streams. La resolución de títulos en cola también usa LavaPlayer cuando está preferido. Colas, loop, seek ±600 s y generación por frecuencia **no cambian**. |
| `audio/AudioTargetValidator.java` | Clasifica destinos en LOCAL / YOUTUBE / **STREAM** (cualquier http(s) válido con host y sin userinfo). `validate(..., allowStreams)` nuevo; la sobrecarga clásica de 3 args conserva el comportamiento previo (sin streams). Errores nuevos: `error.url.invalid_stream`, `error.url.stream_disabled` (con traducciones en/es). |
| `RadioTowersConfig.java` | Claves nuevas: `audioSourceMode` (ver abajo) y `allowStreams` (default `true`). |
| `client/RadioTransmitterScreen.java` | La pestaña de enlace acepta URLs web si YouTube **o** streams están permitidos (antes exigía YouTube). |
| `command/RadioCommands.java` | `/radio record` valida también streams cuando `allowStreams` está activo. |
| `build.gradle` / `gradle.properties` | Repositorio Lavalink + `jarJar` de `dev.arbjerg:lavaplayer:2.2.6` y `dev.lavalink.youtube:v2:1.18.0` (transitivas incluidas: lava-common, httpclient, jackson, rhino, nanojson, natives…). `mod_version` 5.1.4 → **5.2.0**. |
| `assets/.../lang/{en_us,es_es,es_mx}.json` | 2 claves nuevas de error de URL/stream. |
| `test/.../AudioCoreTest.java` | Tests del clasificador de streams y de `normalizeMode`. |

## Configuración (`config/radiotowers-common.toml` aprox.)

- `audioSourceMode = "auto"` *(defecto)*: prueba LavaPlayer primero; si no
  puede cargar la fuente, cae a yt-dlp/FFmpeg (YouTube) o FFmpeg-por-URL
  (streams). `"lavaplayer"`: solo LavaPlayer, sin descargar binarios.
  `"ffmpeg"`: comportamiento anterior a 5.2.0 (yt-dlp + FFmpeg), por si algo
  falla en LavaPlayer en un servidor concreto — es el interruptor de rollback.
- `allowStreams = true` *(defecto)*: admite SoundCloud y URLs http(s)
  directas. Con `false`, solo archivos locales y YouTube (comportamiento 5.1.4).
- `allowYoutube` sigue mandando sobre los enlaces de YouTube como antes.

## Cómo probarlo

1. Descarga el jar `radiotowers-5.2.0.jar` del artifact de la corrida de CI
   (pestaña Actions → corrida → Artifacts; anónimo devuelve 401, hay que entrar
   con sesión).
2. En una **instancia de prueba aparte** (nunca sobre el pack real sin backup),
   reemplaza el jar de RadioTowers por este — nada más cambia: Simple Voice
   Chat sigue siendo el transporte, no hacen falta yt-dlp/ffmpeg compilados
   a mano para las fuentes web en modo `auto`/`lavaplayer`.
3. En el transmisor, pestaña YouTube/URL: pega un enlace de YouTube, uno de
   SoundCloud o un stream directo (mp3/aac). También sirve `/radio stream`.
   Con listas de YouTube la primera pista suena y el resto entra a la cola.

Limitaciones conocidas de esta primera versión:

- El smoke de CI solo verifica arranque del servidor (`Done` sin
  `ResolutionException`) y el contenido del jar; la reproducción real de
  YouTube/SoundCloud se valida a mano en el cliente (los natives de
  LavaPlayer son por plataforma: Windows/Linux x64).
- YouTube puede limitar IPs de servidor compartidas; si LavaPlayer falla al
  cargar, en `auto` se usa yt-dlp/FFmpeg como respaldo.
- La pestaña de la UI sigue llamándose «YouTube / URL»; renombrarla y el
  cassette que *graba* la canción son fases siguientes.

## CI

- `build`: `gradle build` (Java 21, Gradle 8.10.2 vía setup-gradle; el
  proyecto no trae wrapper) + tests + `scripts/verify-lava-jar.py` (clases del
  motor y Jar-in-Jar declarados) → artifact
  `radiotowers-con-lavaplayer`.
- `smoke-server`: servidor NeoForge 21.1.172 aislado con este jar + Simple
  Voice Chat 1.21.1-2.6.22 fijado (`test-server/downloads.txt`), hasta `Done`.
