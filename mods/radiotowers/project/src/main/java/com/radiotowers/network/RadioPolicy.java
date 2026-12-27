package com.radiotowers.network;

import java.util.UUID;

public final class RadioPolicy {
    private RadioPolicy() {}

    public static boolean canEditTransmitter(UUID ownerId, UUID actorId, boolean isOperator) {
        return isOperator || ownerId == null || ownerId.equals(actorId);
    }

    public static boolean canControlMedia(boolean isOperator, boolean requireOperator) {
        return !requireOperator || isOperator;
    }

    public static boolean canUseFrequency(double frequency, double emergencyFrequency, boolean isOperator) {
        return isOperator || !Double.isFinite(frequency) || Math.abs(frequency - emergencyFrequency) >= 0.05;
    }
}
