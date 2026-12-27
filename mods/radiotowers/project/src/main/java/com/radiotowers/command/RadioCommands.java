package com.radiotowers.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.radiotowers.RadioTowersConfig;
import com.radiotowers.audio.AudioStreamManager;
import com.radiotowers.audio.AudioTargetValidator;
import com.radiotowers.item.CassetteTapeItem;
import com.radiotowers.util.RadioText;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.ItemStack;
import com.radiotowers.radio.RadioNetworkManager;
import com.radiotowers.voice.RadioVoicechatPlugin;

import java.util.Collection;
import java.util.List;
import java.util.Locale;

public final class RadioCommands {
    private RadioCommands() {}

    private static String freqText(double freq) {
        return String.format(Locale.ROOT, "%.1f MHz", freq);
    }

    private static Component radio(String key, Object... args) {
        return RadioText.radio(key, args);
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("radio")
                .then(Commands.literal("tune")
                        .then(Commands.argument("frequency", DoubleArgumentType.doubleArg(88.0, 108.0))
                                .executes(ctx -> {
                                    ServerPlayer player = ctx.getSource().getPlayerOrException();
                                    double freq = RadioNetworkManager.normalizeFreq(DoubleArgumentType.getDouble(ctx, "frequency"));
                                    RadioNetworkManager.tunePlayer(player.getUUID(), freq);
                                    RadioVoicechatPlugin.refreshRouting(ctx.getSource().getServer());
                                    ctx.getSource().sendSuccess(() -> radio("command.radiotowers.tuned", freqText(freq)), false);
                                    return 1;
                                })))
                .then(Commands.literal("vol")
                        .then(Commands.argument("volume", IntegerArgumentType.integer(0, 100))
                                .executes(ctx -> {
                                    ServerPlayer player = ctx.getSource().getPlayerOrException();
                                    int vol = IntegerArgumentType.getInteger(ctx, "volume");
                                    RadioNetworkManager.setPlayerVolume(player.getUUID(), vol);
                                    RadioVoicechatPlugin.refreshRouting(ctx.getSource().getServer());
                                    ctx.getSource().sendSuccess(() -> radio("command.radiotowers.volume", vol), false);
                                    return 1;
                                })))
                .then(Commands.literal("off")
                        .executes(ctx -> {
                            ServerPlayer player = ctx.getSource().getPlayerOrException();
                            RadioNetworkManager.untunePlayer(player.getUUID());
                            RadioVoicechatPlugin.refreshRouting(ctx.getSource().getServer());
                            ctx.getSource().sendSuccess(() -> radio("command.radiotowers.off"), false);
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
                            for (RadioNetworkManager.TransmitterNode node : nodes) {
                                Component kind = (node.isRepeater()
                                        ? Component.translatable("command.radiotowers.kind.repeater").withStyle(ChatFormatting.AQUA)
                                        : Component.translatable("command.radiotowers.kind.tower").withStyle(ChatFormatting.GREEN));
                                Component line = RadioText.tr("command.radiotowers.status.node",
                                        kind, freqText(node.frequency()), node.stationName(), (int) node.range());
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
                                            : radio("command.radiotowers.nowplaying.playing", label, q), false);
                                    return 1;
                                })))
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
                .then(Commands.literal("record")
                        .then(Commands.argument("target", StringArgumentType.string())
                                .executes(ctx -> {
                                    String target = StringArgumentType.getString(ctx, "target");
                                    return recordCassette(ctx.getSource(), target, target);
                                })
                                .then(Commands.argument("title", StringArgumentType.greedyString())
                                        .executes(ctx -> recordCassette(
                                                ctx.getSource(),
                                                StringArgumentType.getString(ctx, "target"),
                                                StringArgumentType.getString(ctx, "title")
                                        ))
                                )))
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
        boolean allowStreams;
        try {
            allowYoutube = RadioTowersConfig.ALLOW_YOUTUBE.get();
            allowStreams = RadioTowersConfig.ALLOW_STREAMS.get();
        } catch (RuntimeException ignored) {
            allowYoutube = true;
            allowStreams = true;
        }
        AudioTargetValidator.Validation validation = AudioTargetValidator.validate(
                target, AudioStreamManager.AUDIO_DIR, allowYoutube, allowStreams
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
        if (cleanTitle.isEmpty()) cleanTitle = target;
        CassetteTapeItem.writeTrack(held, target.trim(), cleanTitle);
        String recordedTitle = cleanTitle;
        source.sendSuccess(() -> RadioText.cassette(RadioText.tr("command.radiotowers.record.success", recordedTitle)), false);
        return 1;
    }
}
