---
navigation:
  title: Consola y Audio
  parent: index.md
  position: 4
---

# Consola de estudio, cola y audio

## Canciones locales y cola interactiva

1. Copia archivos **MP3, WAV, OGG o M4A** a `config/radiotowers/audio/` del servidor.
2. Haz clic derecho al transmisor (o usa un **Mando Remoto** con clic derecho / tecla **`K`**).
3. En la pestaña **Canciones**, filtra por nombre, pulsa **Recargar** si añadiste archivos nuevos y haz clic en cualquier pista para reproducirla de inmediato, o usa **`+`** / **`+ Todas`** para enviarla a la cola.
4. En la pestaña **Cola**, puedes ver todas las pistas pendientes, hacer clic en cualquiera para **saltar directamente a ella** sin avanzar una por una, reordenarlas con **`^` / `v`**, quitarlas o vaciar la cola.
5. Los controles de transporte incluyen **Pista anterior (`|<`)**, **-10s / +10s**, **Pausa / Seguir**, **Siguiente (`>|`)**, **Detener** y **Modo Bucle** (Desactivado / Lista / Pista).

La reproducción local usa el decodificador MP3 de Simple Voice Chat, Java Sound para WAV, JOrbis para OGG y FFmpeg para M4A. MP3/WAV/OGG no requieren FFmpeg; M4A sí. Los archivos deben estar directamente dentro de esa carpeta (sin subcarpetas), no superar 128 MB y tener contenido legible.

## YouTube y listas

En la pestaña **YouTube / URL**, pega un enlace de video o playlist. **Reproducir ahora** reemplaza la pista actual; **+ Añadir a la cola** agrega el video o hasta 50 videos de la lista en orden, resolviendo sus títulos en segundo plano.

Si el servidor no encuentra `yt-dlp` o `ffmpeg` en su PATH y `allowAutoDownloadTools` está activado, los descarga automáticamente a `config/radiotowers/bin/` al primer uso (Windows/Linux x64). Con `allowYoutube=false` se bloquean todos los enlaces web. Simple Voice Chat sigue siendo necesario para que se escuche la emisión.

## Mando Remoto de Antena

1. Haz **clic derecho** con el **Mando Remoto** sobre un Transmisor tuyo para enlazarlo.
2. Úsalo con **clic derecho** (o pulsa **`K`** llevándolo en el inventario o ranura Curios) para abrir su consola a distancia dentro del alcance de la torre.
3. **Shift + clic derecho** alterna pausa/reanudación rápida (o enciende/apaga la torre si no hay música activa).

## Comandos

- `/radio list`: muestra archivos locales detectados.
- `/radio play <frecuencia> <archivo>`: reemplaza audio con un archivo local.
- `/radio stream <frecuencia> <url>`: reemplaza audio con YouTube.
- `/radio queue <frecuencia> <archivo-o-url>`: encola archivo o video/lista.
- `/radio nowplaying <frecuencia>`, `/radio skip <frecuencia>`, `/radio clearqueue <frecuencia>` y `/radio stop <frecuencia>`: consulta y controla reproducción.
- `/radio record <archivo-o-url> [título]`: guarda una etiqueta en el casete sostenido en la mano principal; clic derecho en una torre para encolarlo.

El permiso para multimedia se configura en `requireOpForMedia`; el valor predeterminado permite al dueño de la torre controlar la consola. Solo operadores pueden usar la frecuencia reservada de emergencia.
