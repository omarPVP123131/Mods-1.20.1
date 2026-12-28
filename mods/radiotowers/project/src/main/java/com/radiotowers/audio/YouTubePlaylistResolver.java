package com.radiotowers.audio;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;

public final class YouTubePlaylistResolver {
    public static final int MAX_TRACKS = 50;

    public record Video(String id, String title) {
        public String url() {
            return "https://www.youtube.com/watch?v=" + id;
        }
    }

    private YouTubePlaylistResolver() {}

    public static boolean isPlaylistUrl(String value) {
        if (value == null) return false;
        try {
            URI uri = URI.create(value);
            String host = uri.getHost();
            if (host == null || !(host.equalsIgnoreCase("youtube.com")
                    || host.toLowerCase(java.util.Locale.ROOT).endsWith(".youtube.com"))) return false;
            String query = uri.getRawQuery();
            if (query == null) return false;
            for (String parameter : query.split("&")) {
                int separator = parameter.indexOf('=');
                if (separator > 0 && parameter.substring(0, separator).equals("list")
                        && !parameter.substring(separator + 1).isBlank()) return true;
            }
        } catch (IllegalArgumentException ignored) {
            return false;
        }
        return false;
    }

    public static List<Video> parse(Iterable<String> lines) {
        if (lines == null) return List.of();
        List<Video> videos = new ArrayList<>();
        for (String line : lines) {
            if (videos.size() == MAX_TRACKS) break;
            if (line == null) continue;
            int delimiter = line.indexOf("||");
            if (delimiter <= 0 || delimiter + 2 >= line.length()) continue;
            String id = line.substring(0, delimiter).trim();
            String title = line.substring(delimiter + 2).trim();
            if (!id.matches("[A-Za-z0-9_-]{6,}")) continue;
            if (title.isEmpty()) title = "Video " + (videos.size() + 1);
            if (title.length() > 96) title = title.substring(0, 96);
            videos.add(new Video(id, title));
        }
        return List.copyOf(videos);
    }
}
