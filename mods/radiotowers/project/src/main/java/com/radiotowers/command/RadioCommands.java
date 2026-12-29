package com.radiotowers.command;

import com.radiotowers.network.ModNetworking;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.radiotowers.RadioTowersConfig;
import com.radiotowers.audio.AudioStreamManager;
import com.radiotowers.audio.AudioStreamManager.TrackRequest;
import com.radiotowers.audio.AudioTargetValidator;
import com.radiotowers.audio.M3uPlaylistIO;
import com.radiotowers.audio.YoutubeTools;
import com.radiotowers.item.CassetteTapeItem;
import com.radiotowers.util.RadioText;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.ItemStack;
import com.radiotowers.radio.RadioNetworkManager;
import com.radiotowers.radio.Reception;
import com.radiotowers.radio.RadioNetworkSavedData;
import com.radiotowers.voice.RadioVoicechatPlugin;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

public final class RadioCommands {
    private RadioCommands() {}

    private static String freqText(double freq) {
        return String.format(Locale.ROOT, "%.1f MHz", freq);
    }

    /** Frecuencia visible con estilo; al hacer clic copia el numero listo para /radio tune. */
    private static Component freqCopy(double freq) {
        String plain = String.format(Locale.ROOT, "%.1f", freq);
        return Component.literal(freqText(freq)).withStyle(s -> s
                .withClickEvent(new ClickEvent(ClickEvent.Action.COPY_TO_CLIPBOARD, plain))
                .withColor(ChatFormatting.YELLOW));
    }

    /** Etiqueta de lo que suena; al hacer clic copia el texto (util para buscarlo/pegarlo). */
    private static Component labelCopy(String label) {
        return Component.literal(label).withStyle(s -> s
                .withClickEvent(new ClickEvent(ClickEvent.Action.COPY_TO_CLIPBOARD, label)));
    }

    private static Component radio(String key, Object... args) {
        return RadioText.radio(key, args);
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("radio")
                .then(Commands.literal("help")
                        .executes(ctx -> {
                            var src = ctx.getSource();
                            src.sendSuccess(() -> radio("command.radiotowers.help.header"), false);
                            src.sendSuccess(() -> radio("command.radiotowers.help.player"), false);
                            for (String cmd : List.of("tune", "vol", "off", "status", "nowplaying", "recent", "radioalias", "radiosleep", "list", "record", "recordnow", "help")) {
                                src.sendSuccess(() -> radio("command.radiotowers.help." + cmd), false);
                            }
                            if (src.hasPermission(2)) {
                                src.sendSuccess(() -> radio("command.radiotowers.help.op"), false);
                                for (String cmd : List.of("play", "stream", "queue", "skip", "pause", "resume", "rewind", "forward", "clearqueue", "shufflequeue", "playlist", "tools", "requests", "recordfile", "emergency", "stop")) {
                                    src.sendSuccess(() -> radio("command.radiotowers.help." + cmd), false);
                                }
                            }
                            return 1;
                        }))
                .then(Commands.literal("tune")
                        .executes(ctx -> {
                            ServerPlayer player = ctx.getSource().getPlayerOrException();
                            var current = RadioNetworkManager.getPlayerFrequency(player.getUUID());
                            if (current.isEmpty()) {
                                ctx.getSource().sendSuccess(() -> radio("command.radiotowers.tuned_none"), false);
                            } else {
                                double freq = current.get();
                                var signal = Reception.find(player, player.level().dimension(), player.blockPosition(), freq);
                                if (signal.isPresent()) {
                                    String station = signal.get().node().stationName();
                                    String playing = AudioStreamManager.getActiveLabel(freq);
                                    ctx.getSource().sendSuccess(() -> playing.isEmpty()
                                            ? radio("command.radiotowers.tuned_station", freqCopy(freq), station)
                                            : radio("command.radiotowers.tuned_playing", freqCopy(freq), station, labelCopy(playing)), false);
                                } else {
                                    ctx.getSource().sendSuccess(() -> radio("command.radiotowers.tuned", freqCopy(freq)), false);
                                }
                            }
                            return 1;
                        })
                        .then(Commands.argument("frequency", DoubleArgumentType.doubleArg(88.0, 108.0))
                                .suggests((sctx, builder) -> {
                                    var seen = new java.util.LinkedHashSet<String>();
                                    String prefix = builder.getRemaining();
                                    for (var node : RadioNetworkManager.getActiveTransmitters()) {
                                        String f2 = String.format(Locale.ROOT, "%.1f", node.frequency());
                                        if (f2.startsWith(prefix) && seen.add(f2)) builder.suggest(f2);
                                    }
                                    return CompletableFuture.completedFuture(builder.build());
                                })
                                .executes(ctx -> {
                                    ServerPlayer player = ctx.getSource().getPlayerOrException();
                                    double freq = RadioNetworkManager.normalizeFreq(DoubleArgumentType.getDouble(ctx, "frequency"));
                                    RadioNetworkManager.tunePlayer(player.getUUID(), freq);
                                    RadioNetworkSavedData.recordTuned(ctx.getSource().getServer(), player.getUUID(), freq, true);
                                    RadioVoicechatPlugin.refreshRouting(ctx.getSource().getServer());
                                    var signal = Reception.find(player, player.level().dimension(), player.blockPosition(), freq);
                                    if (signal.isPresent()) {
                                        String station = signal.get().node().stationName();
                                        String playing = AudioStreamManager.getActiveLabel(freq);
                                        ctx.getSource().sendSuccess(() -> playing.isEmpty()
                                                ? radio("command.radiotowers.tuned_station", freqCopy(freq), station)
                                                : radio("command.radiotowers.tuned_playing", freqCopy(freq), station, labelCopy(playing)), false);
                                    } else {
                                        ctx.getSource().sendSuccess(() -> radio("command.radiotowers.tuned", freqCopy(freq)), false);
                                    }
                                    return 1;
                                })))
                .then(Commands.literal("vol")
                        .executes(ctx -> {
                            ServerPlayer player = ctx.getSource().getPlayerOrException();
                            int vol = RadioNetworkManager.getPlayerVolume(player.getUUID());
                            String bar = "\u2588".repeat(vol / 10) + "\u2591".repeat(10 - vol / 10);
                            ctx.getSource().sendSuccess(() -> radio("command.radiotowers.volume_current", bar, vol), false);
                            return 1;
                        })
                        .then(Commands.argument("volume", IntegerArgumentType.integer(0, 100))
                                .executes(ctx -> {
                                    ServerPlayer player = ctx.getSource().getPlayerOrException();
                                    int vol = IntegerArgumentType.getInteger(ctx, "volume");
                                    RadioNetworkManager.setPlayerVolume(player.getUUID(), vol);
                                    RadioNetworkSavedData.recordVolume(player.getServer(), player.getUUID(), vol);
                                    RadioVoicechatPlugin.refreshRouting(ctx.getSource().getServer());
                                    ctx.getSource().sendSuccess(() -> radio("command.radiotowers.volume", vol), false);
                                    return 1;
                                })))
                .then(Commands.literal("off")
                        .executes(ctx -> {
                            ServerPlayer player = ctx.getSource().getPlayerOrException();
                            var current = RadioNetworkManager.getPlayerFrequency(player.getUUID());
                            String station = current.map(f2 -> Reception.find(player, player.level().dimension(), player.blockPosition(), f2)
                                    .map(s -> s.node().stationName())
                                    .orElseGet(() -> RadioText.str("message.radiotowers.status.no_signal"))).orElse("");
                            RadioNetworkManager.untunePlayer(player.getUUID());
                            RadioVoicechatPlugin.refreshRouting(ctx.getSource().getServer());
                            ctx.getSource().sendSuccess(() -> current.isEmpty() || station.isEmpty()
                                    ? radio("command.radiotowers.off")
                                    : radio("command.radiotowers.off_station", freqCopy(current.get()), station), false);
                            return 1;
                        }))
                .then(Commands.literal("status")
                        .executes(ctx -> {
                            Collection<RadioNetworkManager.TransmitterNode> nodes = RadioNetworkManager.getActiveTransmitters();
                            if (nodes.isEmpty()) {
                                ctx.getSource().sendSuccess(() -> radio("command.radiotowers.status.empty"), false);
                                return 1;
                            }
                            ctx.getSource().sendSuccess(() -> radio("command.radiotowers.status.header", nodes.size()), false);
                            ServerPlayer player = ctx.getSource().getPlayerOrException();
                            for (RadioNetworkManager.TransmitterNode node : nodes) {
                                Component kind = (node.isRepeater()
                                        ? Component.translatable("command.radiotowers.kind.repeater").withStyle(ChatFormatting.AQUA)
                                        : Component.translatable("command.radiotowers.kind.tower").withStyle(ChatFormatting.GREEN));
                                var line = RadioText.tr("command.radiotowers.status.node",
                                        kind, freqCopy(node.frequency()), node.stationName(), (int) node.range());
                                double dist = node.distanceTo(player.level().dimension(), player.blockPosition());
                                if (Double.isFinite(dist)) {
                                    line.append(RadioText.tr("command.radiotowers.status.distance", (int) Math.round(dist)));
                                }
                                ctx.getSource().sendSuccess(() -> line, false);
                            }
                            return nodes.size();
                        }))
                .then(Commands.literal("nowplaying")
                        .then(Commands.argument("frequency", DoubleArgumentType.doubleArg(88.0, 108.0))
                                .executes(ctx -> {
                                    double freq = DoubleArgumentType.getDouble(ctx, "frequency");
                                    String label = AudioStreamManager.getActiveLabel(freq);
                                    int q = AudioStreamManager.getQueueSize(freq);
                                    ctx.getSource().sendSuccess(() -> label.isEmpty()
                                            ? radio("command.radiotowers.nowplaying.none")
                                            : radio("command.radiotowers.nowplaying.playing", labelCopy(label), q), false);
                                    return 1;
                                })))
                .then(Commands.literal("recent")
                        .executes(ctx -> {
                            ServerPlayer player = ctx.getSource().getPlayerOrException();
                            var recents = RadioNetworkSavedData.get(ctx.getSource().getServer()).getRecentStations(player.getUUID());
                            if (recents.isEmpty()) {
                                ctx.getSource().sendSuccess(() -> radio("command.radiotowers.recent.empty"), false);
                                return 0;
                            }
                            ctx.getSource().sendSuccess(() -> radio("command.radiotowers.recent.header"), false);
                            for (double freq : recents) {
                                String station = Reception.find(player, player.level().dimension(), player.blockPosition(), freq)
                                        .map(s -> s.node().stationName())
                                        .orElseGet(() -> RadioText.str("message.radiotowers.status.no_signal"));
                                var line = RadioText.tr("command.radiotowers.recent.node", freqCopy(freq), station);
                                ctx.getSource().sendSuccess(() -> line, false);
                            }
                            return recents.size();
                        }))
                .then(Commands.literal("list")
                        .executes(ctx -> {
                            List<String> files = AudioStreamManager.listLocalAudioFiles();
                            if (files.isEmpty()) {
                                ctx.getSource().sendSuccess(() -> radio("command.radiotowers.list.empty"), false);
                                return 0;
                            }
                            ctx.getSource().sendSuccess(() -> radio("command.radiotowers.list.header"), false);
                            files.forEach(f -> ctx.getSource().sendSuccess(() -> Component.literal(" - " + f), false));
                            return files.size();
                        }))
                .then(Commands.literal("play")
                        .requires(src -> src.hasPermission(2))
                        .then(Commands.argument("frequency", DoubleArgumentType.doubleArg(88.0, 108.0))
                                .then(Commands.argument("file", StringArgumentType.greedyString())
                                        .executes(ctx -> {
                                            double freq = DoubleArgumentType.getDouble(ctx, "frequency");
                                            String file = StringArgumentType.getString(ctx, "file");
                                            Component msg = AudioStreamManager.startImmediate(ctx.getSource().getServer(), freq, false, file);
                                            ctx.getSource().sendSuccess(() -> RadioText.radio(msg), true);
                                            return 1;
                                        }))))
                .then(Commands.literal("stream")
                        .requires(src -> src.hasPermission(2))
                        .then(Commands.argument("frequency", DoubleArgumentType.doubleArg(88.0, 108.0))
                                .then(Commands.argument("url", StringArgumentType.greedyString())
                                        .executes(ctx -> {
                                            double freq = DoubleArgumentType.getDouble(ctx, "frequency");
                                            String url = StringArgumentType.getString(ctx, "url");
                                            Component msg = AudioStreamManager.startImmediate(ctx.getSource().getServer(), freq, true, url);
                                            ctx.getSource().sendSuccess(() -> RadioText.radio(msg), true);
                                            return 1;
                                        }))))
                .then(Commands.literal("queue")
                        .requires(src -> src.hasPermission(2))
                        .then(Commands.argument("frequency", DoubleArgumentType.doubleArg(88.0, 108.0))
                                .then(Commands.argument("target", StringArgumentType.greedyString())
                                        .executes(ctx -> {
                                            double freq = DoubleArgumentType.getDouble(ctx, "frequency");
                                            String target = StringArgumentType.getString(ctx, "target");
                                            Component msg = AudioStreamManager.enqueue(ctx.getSource().getServer(), freq, target);
                                            ctx.getSource().sendSuccess(() -> RadioText.radio(msg), true);
                                            return 1;
                                        }))))
                .then(Commands.literal("skip")
                        .requires(src -> src.hasPermission(2))
                        .then(Commands.argument("frequency", DoubleArgumentType.doubleArg(88.0, 108.0))
                                .executes(ctx -> {
                                    boolean skipped = AudioStreamManager.skip(ctx.getSource().getServer(), DoubleArgumentType.getDouble(ctx, "frequency"));
                                    ctx.getSource().sendSuccess(() -> radio(skipped
                                            ? "command.radiotowers.skip.ok"
                                            : "command.radiotowers.skip.empty"), false);
                                    return skipped ? 1 : 0;
                                })))
                .then(Commands.literal("pause")
                        .requires(src -> src.hasPermission(2))
                        .then(Commands.argument("frequency", DoubleArgumentType.doubleArg(88.0, 108.0))
                                .executes(ctx -> {
                                    boolean paused = AudioStreamManager.pause(DoubleArgumentType.getDouble(ctx, "frequency"));
                                    ctx.getSource().sendSuccess(() -> radio(paused
                                            ? "message.radiotowers.status.paused"
                                            : "message.radiotowers.error.nothing_to_pause"), false);
                                    return paused ? 1 : 0;
                                })))
                .then(Commands.literal("resume")
                        .requires(src -> src.hasPermission(2))
                        .then(Commands.argument("frequency", DoubleArgumentType.doubleArg(88.0, 108.0))
                                .executes(ctx -> {
                                    boolean resumed = AudioStreamManager.resume(DoubleArgumentType.getDouble(ctx, "frequency"));
                                    ctx.getSource().sendSuccess(() -> radio(resumed
                                            ? "message.radiotowers.status.resumed"
                                            : "message.radiotowers.error.not_paused"), false);
                                    return resumed ? 1 : 0;
                                })))
                .then(Commands.literal("rewind")
                        .requires(src -> src.hasPermission(2))
                        .then(Commands.argument("frequency", DoubleArgumentType.doubleArg(88.0, 108.0))
                                .executes(ctx -> {
                                    boolean sought = AudioStreamManager.seek(
                                            DoubleArgumentType.getDouble(ctx, "frequency"), -10);
                                    ctx.getSource().sendSuccess(() -> radio(sought
                                            ? "command.radiotowers.rewind.ok"
                                            : "command.radiotowers.no_active"), false);
                                    return sought ? 1 : 0;
                                })))
                .then(Commands.literal("forward")
                        .requires(src -> src.hasPermission(2))
                        .then(Commands.argument("frequency", DoubleArgumentType.doubleArg(88.0, 108.0))
                                .executes(ctx -> {
                                    boolean sought = AudioStreamManager.seek(
                                            DoubleArgumentType.getDouble(ctx, "frequency"), 10);
                                    ctx.getSource().sendSuccess(() -> radio(sought
                                            ? "command.radiotowers.forward.ok"
                                            : "command.radiotowers.no_active"), false);
                                    return sought ? 1 : 0;
                                })))
                .then(Commands.literal("clearqueue")
                        .requires(src -> src.hasPermission(2))
                        .then(Commands.argument("frequency", DoubleArgumentType.doubleArg(88.0, 108.0))
                                .executes(ctx -> {
                                    AudioStreamManager.clearQueue(DoubleArgumentType.getDouble(ctx, "frequency"));
                                    ctx.getSource().sendSuccess(() -> radio("message.radiotowers.status.queue_cleared"), false);
                                    return 1;
                                })))
                .then(Commands.literal("shufflequeue")
                        .requires(src -> src.hasPermission(2))
                        .then(Commands.argument("frequency", DoubleArgumentType.doubleArg(88.0, 108.0))
                                .executes(ctx -> {
                                    boolean ok = AudioStreamManager.shuffleQueue(DoubleArgumentType.getDouble(ctx, "frequency"));
                                    ctx.getSource().sendSuccess(() -> radio(ok
                                            ? "command.radiotowers.shufflequeue.ok"
                                            : "command.radiotowers.no_active"), false);
                                    return ok ? 1 : 0;
                                })))
                .then(Commands.literal("record")
                        .then(Commands.argument("target", StringArgumentType.string())
                                .executes(ctx -> {
                                    String target = StringArgumentType.getString(ctx, "target");
                                    return recordCassette(ctx.getSource(), target, null);
                                })
                                .then(Commands.argument("title", StringArgumentType.greedyString())
                                        .executes(ctx -> recordCassette(
                                                ctx.getSource(),
                                                StringArgumentType.getString(ctx, "target"),
                                                StringArgumentType.getString(ctx, "title")
                                        ))
                                )))
                .then(Commands.literal("recordnow")
                        .executes(ctx -> recordNowPlaying(ctx.getSource())))
                .then(Commands.literal("playlist")
                        .requires(src -> src.hasPermission(2))
                        .then(Commands.literal("save")
                                .then(Commands.argument("frequency", DoubleArgumentType.doubleArg(88.0, 108.0))
                                        .executes(ctx -> playlistSave(ctx.getSource(), freqArg(ctx), ""))
                                        .then(Commands.argument("nombre", StringArgumentType.greedyString())
                                                .executes(ctx -> playlistSave(ctx.getSource(), freqArg(ctx),
                                                        StringArgumentType.getString(ctx, "nombre"))))))
                        .then(Commands.literal("load")
                                .then(Commands.argument("frequency", DoubleArgumentType.doubleArg(88.0, 108.0))
                                        .executes(ctx -> playlistLoad(ctx.getSource(), freqArg(ctx), ""))
                                        .then(Commands.argument("nombre", StringArgumentType.greedyString())
                                                .executes(ctx -> playlistLoad(ctx.getSource(), freqArg(ctx),
                                                        StringArgumentType.getString(ctx, "nombre"))))))
                        .then(Commands.literal("list")
                                .executes(ctx -> playlistList(ctx.getSource())))
                        .then(Commands.literal("delete")
                                .then(Commands.argument("frequency", DoubleArgumentType.doubleArg(88.0, 108.0))
                                        .executes(ctx -> playlistDelete(ctx.getSource(), freqArg(ctx), ""))
                                        .then(Commands.argument("nombre", StringArgumentType.greedyString())
                                                .executes(ctx -> playlistDelete(ctx.getSource(), freqArg(ctx),
                                                        StringArgumentType.getString(ctx, "nombre"))))))
                        .then(Commands.literal("export")
                                .then(Commands.argument("frequency", DoubleArgumentType.doubleArg(88.0, 108.0))
                                        .executes(ctx -> playlistExport(ctx.getSource(), freqArg(ctx), ""))
                                        .then(Commands.argument("nombre", StringArgumentType.greedyString())
                                                .executes(ctx -> playlistExport(ctx.getSource(), freqArg(ctx),
                                                        StringArgumentType.getString(ctx, "nombre"))))))
                        .then(Commands.literal("import")
                                .then(Commands.argument("frequency", DoubleArgumentType.doubleArg(88.0, 108.0))
                                        .then(Commands.argument("archivo", StringArgumentType.string())
                                                .executes(ctx -> playlistImport(ctx.getSource(), freqArg(ctx),
                                                        StringArgumentType.getString(ctx, "archivo"), ""))
                                                .then(Commands.argument("nombre", StringArgumentType.greedyString())
                                                        .executes(ctx -> playlistImport(ctx.getSource(), freqArg(ctx),
                                                                StringArgumentType.getString(ctx, "archivo"),
                                                                StringArgumentType.getString(ctx, "nombre"))))))))
                .then(Commands.literal("tools")
                        .requires(src -> src.hasPermission(2))
                        .executes(ctx -> {
                            CommandSourceStack source = ctx.getSource();
                            var server = source.getServer();
                            source.sendSuccess(() -> radio("command.radiotowers.tools.checking"), false);
                            CompletableFuture.supplyAsync(() -> {
                                try {
                                    return YoutubeTools.diagnose();
                                } catch (Exception e) {
                                    throw new CompletionException(e);
                                }
                            }).whenComplete((info, failure) -> server.execute(() -> {
                                if (failure != null || info == null) {
                                    Throwable cause = failure == null ? null : failure.getCause();
                                    String detail = cause == null ? "?" : String.valueOf(cause.getMessage());
                                    source.sendFailure(RadioText.tr("command.radiotowers.tools.failed", detail));
                                    return;
                                }
                                source.sendSuccess(() -> radio("command.radiotowers.tools.ytdlp", info.ytDlpPath(), info.ytDlpVersion()), false);
                                source.sendSuccess(() -> radio("command.radiotowers.tools.ffmpeg", info.ffmpegPath(), info.ffmpegVersion()), false);
                                source.sendSuccess(() -> radio(info.autoDownload()
                                        ? "command.radiotowers.tools.autodownload_on"
                                        : "command.radiotowers.tools.autodownload_off"), false);
                                if (info.lastCheckMillis() > 0) {
                                    String when = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
                                            .withZone(ZoneId.systemDefault())
                                            .format(Instant.ofEpochMilli(info.lastCheckMillis()));
                                    source.sendSuccess(() -> radio("command.radiotowers.tools.lastcheck", when), false);
                                } else {
                                    source.sendSuccess(() -> radio("command.radiotowers.tools.lastcheck_never"), false);
                                }
                            }));
                            return 1;
                        }))
                .then(Commands.literal("request")
                        .then(Commands.argument("texto", StringArgumentType.greedyString())
                                .executes(ctx -> {
                                    ServerPlayer player = ctx.getSource().getPlayerOrException();
                                    Optional<Double> tuned = RadioNetworkManager.getPlayerFrequency(player.getUUID());
                                    if (tuned.isEmpty()) {
                                        ctx.getSource().sendFailure(RadioText.tr("command.radiotowers.request.need_tuned"));
                                        return 0;
                                    }
                                    var result = AudioStreamManager.submitRequest(
                                            player.getName().getString(), tuned.get(),
                                            StringArgumentType.getString(ctx, "texto"));
                                    if (result.ok()) {
                                        ModNetworking.notifyRequestArrived(ctx.getSource().getServer(), tuned.get(),
                                                player.getName().getString(), StringArgumentType.getString(ctx, "texto"));
                                        ctx.getSource().sendSuccess(() -> result.message(), false);
                                        return 1;
                                    }
                                    ctx.getSource().sendFailure(result.message());
                                    return 0;
                                })))
                .then(Commands.literal("requests")
                        .requires(src -> src.hasPermission(2))
                        .then(Commands.argument("frequency", DoubleArgumentType.doubleArg(88.0, 108.0))
                                .executes(ctx -> requestList(ctx.getSource(), freqArg(ctx))))
                        .then(Commands.literal("approve")
                                .then(Commands.argument("frequency", DoubleArgumentType.doubleArg(88.0, 108.0))
                                        .executes(ctx -> requestModerate(ctx.getSource(), freqArg(ctx), 1, true))
                                        .then(Commands.argument("numero", IntegerArgumentType.integer(1, 16))
                                                .executes(ctx -> requestModerate(ctx.getSource(), freqArg(ctx),
                                                        IntegerArgumentType.getInteger(ctx, "numero"), true)))))
                        .then(Commands.literal("deny")
                                .then(Commands.argument("frequency", DoubleArgumentType.doubleArg(88.0, 108.0))
                                        .executes(ctx -> requestModerate(ctx.getSource(), freqArg(ctx), 1, false))
                                        .then(Commands.argument("numero", IntegerArgumentType.integer(1, 16))
                                                .executes(ctx -> requestModerate(ctx.getSource(), freqArg(ctx),
                                                        IntegerArgumentType.getInteger(ctx, "numero"), false))))))
                .then(Commands.literal("recordfile")
                        .requires(src -> src.hasPermission(2))
                        .then(Commands.literal("start")
                                .then(Commands.argument("frequency", DoubleArgumentType.doubleArg(88.0, 108.0))
                                        .executes(ctx -> recordfileStart(ctx.getSource(), freqArg(ctx)))))
                        .then(Commands.literal("stop")
                                .then(Commands.argument("frequency", DoubleArgumentType.doubleArg(88.0, 108.0))
                                        .executes(ctx -> recordfileStop(ctx.getSource(), freqArg(ctx))))))
                .then(Commands.literal("emergency")
                        .requires(src -> src.hasPermission(2))
                        .then(Commands.argument("message", StringArgumentType.greedyString())
                                .executes(ctx -> {
                                    String msg = StringArgumentType.getString(ctx, "message");
                                    double ef = RadioTowersConfig.EMERGENCY_FREQUENCY.get();
                                    String efText = String.format(Locale.ROOT, "%.1f", ef);
                                    Component alert = RadioText.tr("message.radiotowers.emergency.broadcast", efText, msg)
                                            .withStyle(ChatFormatting.RED);
                                    for (ServerPlayer p : ctx.getSource().getServer().getPlayerList().getPlayers()) {
                                        p.sendSystemMessage(alert);
                                        p.playNotifySound(SoundEvents.NOTE_BLOCK_PLING.value(), SoundSource.MASTER, 1.0F, 1.5F);
                                    }
                                    return 1;
                                })))
                .then(Commands.literal("stop")
                        .requires(src -> src.hasPermission(2))
                        .then(Commands.argument("frequency", DoubleArgumentType.doubleArg(88.0, 108.0))
                                .executes(ctx -> {
                                    boolean stopped = AudioStreamManager.stop(DoubleArgumentType.getDouble(ctx, "frequency"));
                                    ctx.getSource().sendSuccess(() -> radio(stopped
                                            ? "message.radiotowers.status.stopped"
                                            : "message.radiotowers.error.no_active_audio"), false);
                                    return stopped ? 1 : 0;
                                }))));
    }

    private static int recordCassette(CommandSourceStack source, String target, String title) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        ItemStack held = player.getMainHandItem();
        if (!(held.getItem() instanceof CassetteTapeItem)) {
            source.sendFailure(RadioText.tr("command.radiotowers.record.hold_cassette"));
            return 0;
        }
        boolean allowYoutube;
        boolean allowGeneric;
        try {
            allowYoutube = RadioTowersConfig.ALLOW_YOUTUBE.get();
        } catch (RuntimeException ignored) {
            allowYoutube = true;
        }
        try {
            allowGeneric = RadioTowersConfig.ALLOW_GENERIC_LINKS.get();
        } catch (RuntimeException ignored) {
            allowGeneric = true;
        }
        AudioTargetValidator.Validation validation = AudioTargetValidator.validate(
                target, AudioStreamManager.AUDIO_DIR, allowYoutube, allowGeneric
        );
        if (!validation.valid()) {
            source.sendFailure(validation.errorComponent());
            return 0;
        }
        String cleanTitle = title == null ? "" : title.trim();
        if (cleanTitle.length() > 64) {
            source.sendFailure(RadioText.tr("command.radiotowers.record.title_too_long"));
            return 0;
        }
        String cleanTarget = target.trim();
        if (cleanTitle.isEmpty()) {
            // Sin título explícito: resolver metadatos (título, duración, autor) en segundo plano.
            var server = source.getServer();
            AudioStreamManager.resolveMetadataAsync(cleanTarget).whenComplete((meta, failure) -> {
                if (server == null) return;
                server.execute(() -> {
                    if (failure != null || meta == null) {
                        Throwable cause = failure == null ? null : failure.getCause();
                        String detail = cause == null ? "?" : String.valueOf(cause.getMessage());
                        source.sendFailure(RadioText.tr("command.radiotowers.tools.failed", detail));
                        return;
                    }
                    CassetteTapeItem.writeTrackFull(held, cleanTarget, meta.title(),
                            meta.durationSeconds(), meta.source(), meta.uploader());
                    source.sendSuccess(() -> RadioText.cassette(
                            RadioText.tr("command.radiotowers.record.success", meta.title())), false);
                });
            });
            return 1;
        }
        CassetteTapeItem.writeTrackFull(held, cleanTarget, cleanTitle, -1,
                AudioStreamManager.sourceOf(cleanTarget), "");
        String recordedTitle = cleanTitle;
        source.sendSuccess(() -> RadioText.cassette(RadioText.tr("command.radiotowers.record.success", recordedTitle)), false);
        return 1;
    }

    private static int requestList(CommandSourceStack source, double freq) {
        List<String> labels = AudioStreamManager.getPendingRequestLabels(freq);
        if (labels.isEmpty()) {
            source.sendSuccess(() -> radio("command.radiotowers.requests.empty", freqText(freq)), false);
            return 0;
        }
        source.sendSuccess(() -> radio("command.radiotowers.requests.header", freqText(freq), labels.size()), false);
        for (int i = 0; i < labels.size(); i++) {
            int number = i + 1;
            String label = labels.get(i);
            source.sendSuccess(() -> Component.literal(" " + number + ". " + label), false);
        }
        return labels.size();
    }

    private static int requestModerate(CommandSourceStack source, double freq, int index, boolean approve) {
        Optional<String> done = approve
                ? AudioStreamManager.approveRequestAt(source.getServer(), freq, index)
                : AudioStreamManager.denyRequestAt(freq, index);
        if (done.isEmpty()) {
            boolean any = !AudioStreamManager.getPendingRequestLabels(freq).isEmpty();
            if (any) {
                source.sendSuccess(() -> radio("command.radiotowers.request.invalid_index", index, freqText(freq)), false);
            } else {
                source.sendSuccess(() -> radio("command.radiotowers.requests.empty", freqText(freq)), false);
            }
            return 0;
        }
        String label = done.get();
        source.sendSuccess(() -> radio(approve
                ? "command.radiotowers.request.approved"
                : "command.radiotowers.request.denied", index, label), false);
        return 1;
    }

    private static int recordfileStart(CommandSourceStack source, double freq) {
        Path file;
        try {
            file = AudioStreamManager.startRecording(freq);
        } catch (IOException e) {
            source.sendFailure(RadioText.tr("command.radiotowers.tools.failed", String.valueOf(e.getMessage())));
            return 0;
        }
        if (file == null) {
            source.sendFailure(RadioText.tr("command.radiotowers.recordfile.already", freqText(freq)));
            return 0;
        }
        String fileName = file.getFileName().toString();
        source.sendSuccess(() -> radio("command.radiotowers.recordfile.started", freqText(freq), fileName), false);
        return 1;
    }

    private static int recordfileStop(CommandSourceStack source, double freq) {
        Path file = AudioStreamManager.stopRecording(freq);
        if (file == null) {
            source.sendFailure(RadioText.tr("command.radiotowers.recordfile.none", freqText(freq)));
            return 0;
        }
        String fileName = file.getFileName().toString();
        source.sendSuccess(() -> radio("command.radiotowers.recordfile.stopped", fileName), false);
        return 1;
    }

    private static double freqArg(CommandContext<CommandSourceStack> ctx) {
        return RadioNetworkManager.normalizeFreq(DoubleArgumentType.getDouble(ctx, "frequency"));
    }

    private static List<RadioNetworkSavedData.PlaylistEntry> currentPlaylistTracks(double freq) {
        List<RadioNetworkSavedData.PlaylistEntry> tracks = new ArrayList<>();
        AudioStreamManager.getCurrentRequest(freq).ifPresent(req ->
                tracks.add(new RadioNetworkSavedData.PlaylistEntry(req.target(), req.label())));
        for (TrackRequest queued : AudioStreamManager.snapshotQueue(freq)) {
            tracks.add(new RadioNetworkSavedData.PlaylistEntry(queued.target(), queued.label()));
        }
        return tracks;
    }

    private static int playlistSave(CommandSourceStack source, double freq, String name) {
        List<RadioNetworkSavedData.PlaylistEntry> tracks = currentPlaylistTracks(freq);
        RadioNetworkSavedData.get(source.getServer()).savePlaylist(freq, name, tracks);
        String display = RadioNetworkSavedData.sanitizePlaylistName(name);
        int count = tracks.size();
        if (display.isEmpty()) {
            source.sendSuccess(() -> radio("command.radiotowers.playlist.saved", count, freqText(freq)), false);
        } else {
            source.sendSuccess(() -> radio("command.radiotowers.playlist.saved_named", count, display, freqText(freq)), false);
        }
        return 1;
    }

    private static int playlistLoad(CommandSourceStack source, double freq, String name) {
        List<RadioNetworkSavedData.PlaylistEntry> saved =
                RadioNetworkSavedData.get(source.getServer()).getPlaylist(freq, name);
        if (saved.isEmpty()) {
            source.sendSuccess(() -> radio("command.radiotowers.playlist.none", freqText(freq)), false);
            return 0;
        }
        List<TrackRequest> requests = new ArrayList<>();
        for (RadioNetworkSavedData.PlaylistEntry entry : saved) {
            requests.add(new TrackRequest(
                    !AudioStreamManager.sourceOf(entry.target()).equals("local"),
                    entry.target(), entry.label()));
        }
        int added = AudioStreamManager.enqueueRequests(source.getServer(), freq, requests);
        source.sendSuccess(() -> radio("command.radiotowers.playlist.loaded", added, freqText(freq)), false);
        return added;
    }

    private static int playlistList(CommandSourceStack source) {
        RadioNetworkSavedData data = RadioNetworkSavedData.get(source.getServer());
        List<RadioNetworkSavedData.PlaylistInfo> all = data.listPlaylists();
        if (all.isEmpty()) {
            source.sendSuccess(() -> radio("command.radiotowers.playlist.empty"), false);
            return 0;
        }
        source.sendSuccess(() -> radio("command.radiotowers.playlist.header"), false);
        for (RadioNetworkSavedData.PlaylistInfo info : all) {
            String display = info.name().isEmpty()
                    ? RadioText.str("command.radiotowers.playlist.default_name")
                    : info.name();
            String lineFreq = freqText(info.frequency());
            int count = info.size();
            source.sendSuccess(() -> radio("command.radiotowers.playlist.line", lineFreq, display, count), false);
        }
        return all.size();
    }

    private static int playlistDelete(CommandSourceStack source, double freq, String name) {
        boolean deleted = RadioNetworkSavedData.get(source.getServer()).deletePlaylist(freq, name);
        source.sendSuccess(() -> radio(deleted
                ? "command.radiotowers.playlist.deleted"
                : "command.radiotowers.playlist.none", freqText(freq)), false);
        return deleted ? 1 : 0;
    }

    private static int playlistExport(CommandSourceStack source, double freq, String name) {
        List<RadioNetworkSavedData.PlaylistEntry> saved =
                RadioNetworkSavedData.get(source.getServer()).getPlaylist(freq, name);
        if (saved.isEmpty()) {
            source.sendSuccess(() -> radio("command.radiotowers.playlist.none", freqText(freq)), false);
            return 0;
        }
        String display = RadioNetworkSavedData.sanitizePlaylistName(name);
        String tag = display.isEmpty() ? "default"
                : display.replace(' ', '_').replaceAll("[^A-Za-z0-9_-]", "_");
        String fileName = RadioNetworkSavedData.freqKey(freq) + "_" + tag + ".m3u";
        Path file = AudioStreamManager.AUDIO_DIR.resolve("playlists").resolve(fileName);
        try {
            List<M3uPlaylistIO.Track> tracks = new ArrayList<>();
            for (RadioNetworkSavedData.PlaylistEntry entry : saved) {
                tracks.add(new M3uPlaylistIO.Track(entry.target(), entry.label()));
            }
            M3uPlaylistIO.write(file, tracks);
        } catch (IOException e) {
            source.sendFailure(RadioText.tr("command.radiotowers.tools.failed", String.valueOf(e.getMessage())));
            return 0;
        }
        int count = saved.size();
        source.sendSuccess(() -> radio("command.radiotowers.playlist.exported", fileName, count), false);
        return 1;
    }

    private static int playlistImport(CommandSourceStack source, double freq, String fileArg, String name) {
        Path fileNamePath = Path.of(fileArg == null ? "" : fileArg.trim()).getFileName();
        String base = fileNamePath == null ? "" : fileNamePath.toString();
        if (!base.toLowerCase(Locale.ROOT).endsWith(".m3u")) base = base + ".m3u";
        final String baseName = base;
        Path file = AudioStreamManager.AUDIO_DIR.resolve("playlists").resolve(baseName);
        if (!Files.isRegularFile(file)) {
            source.sendSuccess(() -> radio("command.radiotowers.playlist.file_none", baseName), false);
            return 0;
        }
        List<M3uPlaylistIO.Track> tracks;
        try {
            tracks = M3uPlaylistIO.read(file, RadioNetworkSavedData.MAX_PLAYLIST_TRACKS);
        } catch (IOException e) {
            source.sendFailure(RadioText.tr("command.radiotowers.tools.failed", String.valueOf(e.getMessage())));
            return 0;
        }
        List<RadioNetworkSavedData.PlaylistEntry> entries = new ArrayList<>();
        for (M3uPlaylistIO.Track track : tracks) {
            entries.add(new RadioNetworkSavedData.PlaylistEntry(track.target(), track.label()));
        }
        RadioNetworkSavedData.get(source.getServer()).savePlaylist(freq, name, entries);
        int count = entries.size();
        source.sendSuccess(() -> radio("command.radiotowers.playlist.imported", count, baseName, freqText(freq)), false);
        return count;
    }

    /** Graba en el casete en mano lo que está sonando en la frecuencia sintonizada. */
    private static int recordNowPlaying(CommandSourceStack source) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        ItemStack held = player.getMainHandItem();
        if (!(held.getItem() instanceof CassetteTapeItem)) {
            source.sendFailure(RadioText.tr("command.radiotowers.record.hold_cassette"));
            return 0;
        }
        Optional<Double> tuned = RadioNetworkManager.getPlayerFrequency(player.getUUID());
        if (tuned.isEmpty()) {
            source.sendFailure(RadioText.tr("command.radiotowers.recordnow.need_tuned"));
            return 0;
        }
        double freq = tuned.get();
        Optional<TrackRequest> current = AudioStreamManager.getCurrentRequest(freq);
        if (current.isEmpty()) {
            source.sendFailure(RadioText.tr("command.radiotowers.recordnow.nothing", freqText(freq)));
            return 0;
        }
        TrackRequest request = current.get();
        String label = request.label();
        if (label.startsWith("YT: ")) label = label.substring(4);
        long duration = AudioStreamManager.getDurationSeconds(freq);
        CassetteTapeItem.writeTrackFull(held, request.target(), label, duration,
                AudioStreamManager.sourceOf(request.target()), "");
        String recordedTitle = label;
        source.sendSuccess(() -> RadioText.cassette(RadioText.tr("command.radiotowers.recordnow.success", recordedTitle)), false);
        return 1;
    }
}
