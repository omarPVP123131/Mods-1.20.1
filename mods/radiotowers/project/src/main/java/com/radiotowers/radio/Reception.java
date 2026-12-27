package com.radiotowers.radio;

import com.radiotowers.client.CuriosCompat;
import com.radiotowers.registry.ModItems;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;

import java.util.Comparator;
import java.util.Optional;

/** Decide que estacion recibe un jugador, incluido el enlace del Sintetizador Multidimensional. */
public final class Reception {
    /** distance es -1 cuando la torre esta en otra dimension. */
    public record Signal(RadioNetworkManager.TransmitterNode node, double quality, int distance, boolean dimensional) {}

    private Reception() {}

    public static boolean hasSynthesizer(Player player) {
        if (player == null) return false;
        if (player.getInventory().hasAnyMatching(s -> s.is(ModItems.DIMENSIONAL_SYNTHESIZER.get()))) {
            return true;
        }
        return CuriosCompat.hasSynthesizer(player);
    }

    public static Optional<Signal> find(Player player, ResourceKey<Level> dim, BlockPos pos, double frequency) {
        Optional<RadioNetworkManager.TransmitterNode> near =
                RadioNetworkManager.findNearestTransmitterInRange(dim, pos, frequency);
        if (near.isPresent()) {
            RadioNetworkManager.TransmitterNode n = near.get();
            return Optional.of(new Signal(n, n.signalQuality(dim, pos), (int) Math.round(n.distanceTo(dim, pos)), false));
        }
        if (!hasSynthesizer(player)) return Optional.empty();
        double freq = RadioNetworkManager.normalizeFreq(frequency);
        return RadioNetworkManager.getActiveTransmitters().stream()
                .filter(n -> Math.abs(n.frequency() - freq) < 0.05)
                .min(Comparator.comparing(RadioNetworkManager.TransmitterNode::isRepeater)
                        .thenComparing(n -> !n.dimension().equals(dim))
                        .thenComparingDouble(n -> n.dimension().equals(dim) ? n.distanceTo(dim, pos) : 0.0)
                        .thenComparingLong(n -> n.pos().asLong()))
                .map(n -> new Signal(n, 1.0,
                        n.dimension().equals(dim) ? (int) Math.round(n.distanceTo(dim, pos)) : -1, true));
    }
}
