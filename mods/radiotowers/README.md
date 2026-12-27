# RadioTowers 5.1.4 mejorada (NeoForge 1.21.1)

RadioTowers 5.1.4 recuperada de Drive (fuentes propias del autor) con una serie
de mejoras que **mantienen intacto el motor yt-dlp/FFmpeg → PCM 48 kHz → Opus
(Simple Voice Chat)**: alcance por antena, repetidores, ducking, energía FE y
colas por frecuencia no cambian. Ver `upstream.txt` (procedencia) y el workflow
[`build-radiotowers.yml`](../../.github/workflows/build-radiotowers.yml), que
compila + prueba (`gradle build`) y hace smoke test de arranque del servidor.

> Estado: la antigua ruta 5.2.0 con LavaPlayer quedó **aparcada** (respaldo en
> el entorno del autor); esta es la línea vigente.

## Mejoras sobre la 5.1.4 original

| Área | Qué incluye |
|---|---|
| **YouTube robusto** | Resolución por `--dump-single-json` (título, URL, `http_headers`, duración y autor buscados **por nombre**, sin parsear líneas posicionales), caché TTL 5 min de medios y listas, formato `bestaudio/best`, `--retries 3`, timeout configurable. Los errores de reproducción se muestran en la consola del transmisor. Cookies (`--cookies`) y proxy opcionales por config. |
| **Fuentes y búsqueda** | Enlaces genéricos vía yt-dlp (SoundCloud, Bandcamp, Twitch, radios…) con bloqueo de destinos locales/privados; botón **Buscar en web** en la pestaña LINK (`ytsearch5:` → primer resultado); listas genéricas expandidas con `--flat-playlist -J`. |
| **Estación** | Playlist persistente por frecuencia en `SavedData` (sobrevive reinicios; v2 compatible con v1) con `/radio playlist save\|load\|list\|delete <frecuencia>`; botón de **shuffle** junto al loop; progreso `posición / duración` de la pista actual en la pantalla. Reordenar cola con ↑/↓ ya existía y se mantiene. |
| **Casetes** | Guardan además duración, origen (YouTube/enlace/búsqueda/local) y autor, visibles en el tooltip. `/radio record <destino>` sin título resuelve los metadatos solo; `/radio recordnow` graba **lo que suena** en tu frecuencia sintonizada. |
| **Locales** | Subcarpetas seguras dentro de `config/radiotowers/audio/` (rutas relativas confinadas al directorio, sin `..` ni saltos por symlink); FLAC, Opus, WebM y AAC decodificados por FFmpeg en streaming (MP3/WAV/OGG siguen nativos, con reintento FFmpeg si el decoder falla). Listados de hasta 512 archivos. |
| **Operación** | `/radio tools` (rutas y versiones de yt-dlp/FFmpeg, autodescarga y último chequeo, en segundo plano). Config nueva: `allowGenericLinks`, `ytDlpCookiesFile`, `ytDlpProxy`, `resolveTimeoutSeconds` y `maxSimultaneousStreams`. |

## Comandos nuevos

```
/radio playlist save <frecuencia>     Guardar la cola actual (+ la que suena) como playlist de esa frecuencia
/radio playlist load <frecuencia>     Cargar la playlist guardada en la cola
/radio playlist list                  Listar frecuencias con playlist guardada
/radio playlist delete <frecuencia>   Borrar la playlist guardada
/radio recordnow                      Grabar en el casete en mano lo que suena en tu frecuencia
/radio tools                          (OP) Diagnóstico de yt-dlp/FFmpeg
/radio record <destino> [título]      Sin título: resuelve título/duración/autor solo
```

## Notas técnicas

- `YtDlpJsonParser` y `YoutubeResolveCache` son clases puras (sin Minecraft) y
  están cubiertas por tests (`YtDlpJsonParserTest`), igual que el validador
  (subcarpetas, genéricos, búsqueda) y el shuffle del motor (`RadioAudioEngine`).
- `RadioNetworkSavedData` pasa a formato v2 añadiendo la lista `Playlists`;
  los datos v1 siguen cargando igual (las listas nuevas simplemente no existen).
- `StationStatePayload` añade al final `lastError`, `positionSeconds`,
  `durationSeconds` y `shuffle` (emisor y receptor son el mismo mod).
