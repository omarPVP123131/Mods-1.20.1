package com.radiotowers.network;

import com.radiotowers.RadioTowersMod;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

public record RadioActionPayload(
        Action action,
        BlockPos pos,
        double frequency,
        boolean powered,
        int volume,
        String text
) implements CustomPacketPayload {

    public enum Action {
        UPDATE_TRANSMITTER,
        UPDATE_RECEIVER,
        UPDATE_PORTABLE,
        PLAY_LOCAL,
        STREAM_YOUTUBE,
        ENQUEUE_MEDIA,
        SKIP_MEDIA,
        STOP_MEDIA,
        OPEN_DIRECTORY,
        PAUSE_MEDIA,
        RESUME_MEDIA,
        REWIND_MEDIA,
        FORWARD_MEDIA,
        REFRESH_LOCAL_AUDIO,
        PLAY_QUEUE_INDEX,
        REMOVE_QUEUE_INDEX,
        MOVE_QUEUE_UP,
        MOVE_QUEUE_DOWN,
        PREVIOUS_MEDIA,
        CYCLE_LOOP,
        CLEAR_QUEUE,
        ENQUEUE_ALL_LOCAL,
        OPEN_REMOTE_CONSOLE,
        SCREEN_CLOSED,
        TOGGLE_SHUFFLE,
        SEARCH_YOUTUBE,
        SEARCH_VIDEOS,
        PLAY_NEXT_MEDIA,
        APPROVE_REQUEST,
        DENY_REQUEST,
        SUBMIT_REQUEST,
        OPEN_REQUEST_TICKET,
        SET_VOLUME,
        OPEN_PORTABLE;

        public static final StreamCodec<ByteBuf, Action> STREAM_CODEC =
                ByteBufCodecs.VAR_INT.map(i -> Action.values()[Math.max(0, Math.min(Action.values().length - 1, i))], Enum::ordinal);
    }

    public static final Type<RadioActionPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(RadioTowersMod.MOD_ID, "radio_action"));

    public static final StreamCodec<ByteBuf, RadioActionPayload> STREAM_CODEC = StreamCodec.composite(
            Action.STREAM_CODEC, RadioActionPayload::action,
            BlockPos.STREAM_CODEC, RadioActionPayload::pos,
            ByteBufCodecs.DOUBLE, RadioActionPayload::frequency,
            ByteBufCodecs.BOOL, RadioActionPayload::powered,
            ByteBufCodecs.VAR_INT, RadioActionPayload::volume,
            ByteBufCodecs.stringUtf8(256), RadioActionPayload::text,
            RadioActionPayload::new
    );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
