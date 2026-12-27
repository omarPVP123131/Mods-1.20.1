package com.radiotowers.audio;

public record DecodedAudio(int sampleRate, int channels, short[] samples) {}
