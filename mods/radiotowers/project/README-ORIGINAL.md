# Radio Towers 5.1.4 — NeoForge 1.21.1

Radio towers, FE energy, studio voice, spatial speakers, repeaters, portable radios, station radar, cassettes, and in-game guides.

## What must be installed

- Install this mod on the server and every client.
- **Simple Voice Chat** is required on the server and clients for voice and all radio audio.
- Players do not need FFmpeg, yt-dlp, Patchouli, GuideME, or Curios to use the built-in manual, MP3/WAV/OGG playback, portable radio, or radar. M4A playback uses FFmpeg; Patchouli/GuideME add optional guide views; Curios adds an optional belt slot.
- Local MP3/WAV/OGG playback is included. WAV uses Java Sound; MP3 uses Simple Voice Chat's decoder; OGG uses the JOrbis classes supplied by Simple Voice Chat, not bundled separately.
- Local M4A playback is decoded by FFmpeg. The server host can use `ffmpeg` from PATH or let the mod download it on first use.
- YouTube video and playlist support is optional. The **server host** can use `yt-dlp` and `ffmpeg` from PATH; the mod checks yt-dlp against the current official release and refreshes stale copies, and downloads missing tools into `config/radiotowers/bin/`. Automatic downloads support Windows x64 and Linux x64. Clients/players do not download or install them.

## Local music browser

Copy MP3, WAV, OGG, or M4A files directly into `config/radiotowers/audio/` on the server. Right-click a transmitter, select **Explorar**, filter by name or scroll, and click a filename. Press **Recargar** to scan for files added while the game is open. **Reproducir** replaces the current playback; **Añadir a la cola** enqueues it. Local files must be readable, non-empty, below 128 MB, and directly in that folder (no subfolders).

## YouTube videos and playlists

Paste a YouTube video or playlist link into the transmitter console. **Reproducir** replaces playback; **Añadir a la cola** enqueues the link and plays up to 50 playlist videos in order. The server extracts/processes them using `yt-dlp` and `ffmpeg`; when automatic installation is needed, the server downloads the binaries from their GitHub releases and verifies their SHA-256 checksums. Updates to YouTube may require updating `yt-dlp`. Follow the rules and rights for content being played.

## How the radio works

- Place the transmitter, stack antenna segments directly above it, then place the tip on top. Default range is `150 + 80 × segments` blocks; the tip multiplies the total by `1.35`. The default maximum height is 128 segments.
- The default battery holds `50,000 FE`. Consumption is `10 FE/tick + 2 FE/tick per segment`, charged once per second of game time. FE-compatible mod cables can charge the transmitter; insufficient energy powers it off. Redstone control is configurable.
- Tune a portable radio or receiver to an active station and remain inside network coverage. If there are no speakers, only tuned radio/receiver listeners hear the station.
- A powered 3D speaker must match the frequency and be covered by an active transmitter/repeater. Its default local listening radius is 28 blocks.
- Repeaters link to the nearest active transmitter or repeater on the same frequency. Their default base range is 450 blocks plus their antenna bonuses.
- A live studio microphone forwards Simple Voice Chat near a station. Auto-ducking lowers music to 40% while voice is active and for 700 ms afterward.
- The portable radio opens its station radar with `R`; it works from inventory or offhand without Curios. The radar lists up to 32 nearby nodes, nearest first.
- `91.1 MHz` is reserved for operators. The built-in manual is available from the Radio Manual item; optional Patchouli and GuideME integrations provide additional guide views.

## Useful commands

- `/radio list`
- `/radio play <frequency> <file>`
- `/radio stream <frequency> <YouTube URL>`
- `/radio queue <frequency> <file-or-URL>`
- `/radio nowplaying <frequency>`
- `/radio skip <frequency>`
- `/radio pause <frequency>`, `/radio resume <frequency>`, `/radio rewind <frequency>`, and `/radio forward <frequency>` control the shared station playback (10-second seeks).
- `/radio clearqueue <frequency>`
- `/radio stop <frequency>`
- `/radio record <file-or-URL> [title]` while holding a cassette; right-click it on a transmitter to queue it
- `/radio emergency <message>` (operator only)

The common configuration is in `config/radiotowers-common.toml`. Owners control their transmitter; operator-only media control can also be enabled there.
