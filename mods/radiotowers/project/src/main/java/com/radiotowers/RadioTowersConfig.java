package com.radiotowers;

import net.neoforged.neoforge.common.ModConfigSpec;

public final class RadioTowersConfig {
    public static final ModConfigSpec.Builder BUILDER = new ModConfigSpec.Builder();
    public static final ModConfigSpec SPEC;

    public static final ModConfigSpec.DoubleValue BASE_RANGE;
    public static final ModConfigSpec.DoubleValue RANGE_PER_SEGMENT;
    public static final ModConfigSpec.DoubleValue TIP_MULTIPLIER;
    public static final ModConfigSpec.IntValue MAX_ANTENNA_HEIGHT;
    public static final ModConfigSpec.DoubleValue REPEATER_BASE_RANGE;
    public static final ModConfigSpec.DoubleValue SPEAKER_AUDIO_RADIUS;
    public static final ModConfigSpec.DoubleValue STUDIO_MIC_RADIUS;
    public static final ModConfigSpec.DoubleValue CLEAN_SIGNAL_RATIO;
    public static final ModConfigSpec.BooleanValue REQUIRE_OP_FOR_MEDIA;
    public static final ModConfigSpec.BooleanValue ALLOW_REDSTONE_CONTROL;
    public static final ModConfigSpec.BooleanValue REQUIRE_ENERGY;
    public static final ModConfigSpec.IntValue ENERGY_CAPACITY;
    public static final ModConfigSpec.IntValue BASE_ENERGY_DRAIN;
    public static final ModConfigSpec.IntValue ENERGY_PER_SEGMENT;
    public static final ModConfigSpec.DoubleValue DUCKING_MULTIPLIER;
    public static final ModConfigSpec.DoubleValue EMERGENCY_FREQUENCY;
    public static final ModConfigSpec.BooleanValue ALLOW_YOUTUBE;
    public static final ModConfigSpec.BooleanValue ALLOW_AUTO_DOWNLOAD_TOOLS;
    public static final ModConfigSpec.ConfigValue<String> YTDLP_COOKIES_FILE;
    public static final ModConfigSpec.ConfigValue<String> YTDLP_PROXY;
    public static final ModConfigSpec.BooleanValue ALLOW_GENERIC_LINKS;
    public static final ModConfigSpec.IntValue RESOLVE_TIMEOUT_SECONDS;
    public static final ModConfigSpec.IntValue MAX_SIMULTANEOUS_STREAMS;
    public static final ModConfigSpec.BooleanValue NORMALIZE_LOUDNESS;
    public static final ModConfigSpec.DoubleValue FADE_SECONDS;
    public static final ModConfigSpec.BooleanValue AUTO_DJ_ENABLED;
    public static final ModConfigSpec.BooleanValue AUTO_ACCEPT_REQUESTS;
    public static final ModConfigSpec.IntValue MAX_RECORDING_MINUTES;

    static {
        BUILDER.push("torres");
        BASE_RANGE = BUILDER.comment("Alcance base en bloques de un transmisor sin segmentos.")
                .defineInRange("baseRange", 150.0, 16.0, 10000.0);
        RANGE_PER_SEGMENT = BUILDER.comment("Alcance extra en bloques por cada segmento de antena.")
                .defineInRange("rangePerSegment", 80.0, 10.0, 2000.0);
        TIP_MULTIPLIER = BUILDER.comment("Multiplicador con Punta de Antena arriba.")
                .defineInRange("tipMultiplier", 1.35, 1.0, 5.0);
        MAX_ANTENNA_HEIGHT = BUILDER.comment("Altura maxima de antena contada.")
                .defineInRange("maxAntennaHeight", 128, 1, 320);
        REPEATER_BASE_RANGE = BUILDER.comment("Alcance base de un Repetidor de Senal.")
                .defineInRange("repeaterBaseRange", 450.0, 50.0, 5000.0);
        CLEAN_SIGNAL_RATIO = BUILDER.comment("Fraccion del radio donde la senal es 100% limpia.")
                .defineInRange("cleanSignalRatio", 0.7, 0.1, 1.0);
        ALLOW_REDSTONE_CONTROL = BUILDER.comment("Permite controlar el transmisor con Redstone.")
                .define("allowRedstoneControl", true);
        BUILDER.pop();

        BUILDER.push("energia");
        REQUIRE_ENERGY = BUILDER.comment("Si es true, el transmisor consume FE (Forge Energy) de la bateria interna.")
                .define("requireEnergy", true);
        ENERGY_CAPACITY = BUILDER.comment("Capacidad maxima de bateria interna del transmisor en FE.")
                .defineInRange("energyCapacity", 50000, 1000, 10000000);
        BASE_ENERGY_DRAIN = BUILDER.comment("Consumo base en FE/tick con la torre encendida.")
                .defineInRange("baseEnergyDrain", 10, 0, 10000);
        ENERGY_PER_SEGMENT = BUILDER.comment("Consumo extra en FE/tick por cada segmento de antena.")
                .defineInRange("energyPerSegment", 2, 0, 1000);
        BUILDER.pop();

        BUILDER.push("audio");
        STUDIO_MIC_RADIUS = BUILDER.comment("Radio en bloques para capturar voz en cabina.")
                .defineInRange("studioMicRadius", 6.0, 1.0, 32.0);
        SPEAKER_AUDIO_RADIUS = BUILDER.comment("Radio de escucha de un Altavoz 3D.")
                .defineInRange("speakerAudioRadius", 28.0, 4.0, 128.0);
        REQUIRE_OP_FOR_MEDIA = BUILDER.comment("Solo operadores pueden reproducir MP3/YouTube.")
                .define("requireOpForMedia", false);
        DUCKING_MULTIPLIER = BUILDER.comment("Factor de volumen de la musica cuando alguien habla por microfono (0.4 = baja un 60%).")
                .defineInRange("duckingMultiplier", 0.4, 0.1, 1.0);
        EMERGENCY_FREQUENCY = BUILDER.comment("Frecuencia reservada de emergencia.")
                .defineInRange("emergencyFrequency", 91.1, 88.0, 108.0);
        ALLOW_YOUTUBE = BUILDER.comment("Permite enlaces de YouTube (videos y listas). Si es false, YouTube se bloquea y solo se admite audio local.")
                .define("allowYoutube", true);
        ALLOW_AUTO_DOWNLOAD_TOOLS = BUILDER.comment("Permite descargar yt-dlp y FFmpeg automaticamente a config/radiotowers/bin cuando faltan.")
                .define("allowAutoDownloadTools", true);
        ALLOW_GENERIC_LINKS = BUILDER.comment("Permite enlaces de otros sitios (SoundCloud, Bandcamp, Twitch, radios...) resueltos con yt-dlp. Los destinos locales/privados siempre se bloquean.")
                .define("allowGenericLinks", true);
        YTDLP_COOKIES_FILE = BUILDER.comment("Archivo cookies.txt para yt-dlp (YouTube puede pedir login). Ruta absoluta o relativa a config/radiotowers/. Vacio = no usar cookies.")
                .define("ytDlpCookiesFile", "");
        YTDLP_PROXY = BUILDER.comment("Proxy para yt-dlp, p. ej. http://127.0.0.1:1080 o socks5://127.0.0.1:1080. Vacio = sin proxy.")
                .define("ytDlpProxy", "");
        RESOLVE_TIMEOUT_SECONDS = BUILDER.comment("Tiempo maximo (segundos) esperando a yt-dlp al resolver un enlace.")
                .defineInRange("resolveTimeoutSeconds", 30, 5, 120);
        MAX_SIMULTANEOUS_STREAMS = BUILDER.comment("Maximo de pistas sonando a la vez en todas las frecuencias.")
                .defineInRange("maxSimultaneousStreams", 4, 1, 16);
        NORMALIZE_LOUDNESS = BUILDER.comment("Normaliza el volumen entre pistas con loudnorm de FFmpeg (-16 LUFS). Aplica al audio tratado por FFmpeg (remoto y local en streaming).")
                .define("normalizeLoudness", false);
        FADE_SECONDS = BUILDER.comment("Fundido de entrada/salida entre pistas en segundos (0 = desactivado). El fundido de salida solo aplica cuando se conoce la duracion de la pista.")
                .defineInRange("fadeSeconds", 0.0, 0.0, 5.0);
        AUTO_DJ_ENABLED = BUILDER.comment("Auto-DJ: cuando una estacion no suena nada y su cola esta vacia, sigue su playlist guardada (la 'day'/'night' segun la hora del juego, o la predeterminada).")
                .define("autoDjEnabled", false);
        AUTO_ACCEPT_REQUESTS = BUILDER.comment("Autoaceptar peticiones de oyentes (ticket y /radio request): entran directas a la cola sin revision manual del DJ. Si es false, quedan en la bandeja hasta aprobarlas en la consola o con /radio requests approve.")
                .define("autoAcceptRequests", true);
        MAX_RECORDING_MINUTES = BUILDER.comment("Duracion maxima en minutos de una grabacion de estacion (/radio recordfile).")
                .defineInRange("maxRecordingMinutes", 15, 1, 120);
        BUILDER.pop();

        SPEC = BUILDER.build();
    }

    private RadioTowersConfig() {}
}
