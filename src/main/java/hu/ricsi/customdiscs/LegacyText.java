package hu.ricsi.customdiscs;

import java.util.ArrayList;
import java.util.List;

/**
 * '&' szinkodos szoveget (es &#RRGGBB hex szint) alakit at Minecraft text component JSON-ra.
 * Erre a jukebox_song "description" mezojehez van szukseg.
 */
final class LegacyText {

    private static final String[] COLOR_NAMES = {
            "black", "dark_blue", "dark_green", "dark_aqua", "dark_red", "dark_purple", "gold", "gray",
            "dark_gray", "blue", "green", "aqua", "red", "light_purple", "yellow", "white"
    };

    private LegacyText() {
    }

    /** Legacy szinkodok ertelmezese a Bukkit API-nak atadott String-ekhez (pl. resource pack prompt). */
    static String toLegacy(String input) {
        if (input == null) {
            return "";
        }
        return input.replace('&', '§').replace("§§", "&");
    }

    /** Component JSON, amit a datapack "description" mezojebe irunk. */
    static String toComponentJson(String input) {
        List<Run> runs = parse(input == null ? "" : input);
        if (runs.isEmpty()) {
            return "{\"text\":\"\",\"italic\":false}";
        }

        StringBuilder sb = new StringBuilder();
        sb.append("{\"text\":\"\",\"italic\":false,\"extra\":[");
        for (int i = 0; i < runs.size(); i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(runs.get(i).toJson());
        }
        return sb.append("]}").toString();
    }

    private static List<Run> parse(String input) {
        List<Run> runs = new ArrayList<>();
        Style style = new Style();
        StringBuilder text = new StringBuilder();

        int i = 0;
        while (i < input.length()) {
            char c = input.charAt(i);
            boolean marker = (c == '&' || c == '§') && i + 1 < input.length();
            if (!marker) {
                text.append(c);
                i++;
                continue;
            }

            char code = Character.toLowerCase(input.charAt(i + 1));

            // &#RRGGBB
            if (code == '#' && i + 8 <= input.length() - 1) {
                String hex = input.substring(i + 2, i + 8);
                if (hex.matches("(?i)[0-9a-f]{6}")) {
                    flush(runs, text, style);
                    style = style.withColor("#" + hex.toLowerCase(java.util.Locale.ROOT));
                    i += 8;
                    continue;
                }
            }

            int colorIndex = "0123456789abcdef".indexOf(code);
            if (colorIndex >= 0) {
                flush(runs, text, style);
                style = new Style().withColor(COLOR_NAMES[colorIndex]);
                i += 2;
                continue;
            }
            if ("klmno".indexOf(code) >= 0) {
                flush(runs, text, style);
                style = style.withDecoration(code);
                i += 2;
                continue;
            }
            if (code == 'r') {
                flush(runs, text, style);
                style = new Style();
                i += 2;
                continue;
            }

            text.append(c);
            i++;
        }
        flush(runs, text, style);
        return runs;
    }

    private static void flush(List<Run> runs, StringBuilder text, Style style) {
        if (text.length() > 0) {
            runs.add(new Run(text.toString(), style));
            text.setLength(0);
        }
    }

    private record Run(String text, Style style) {
        String toJson() {
            StringBuilder sb = new StringBuilder("{\"text\":").append(Json.quote(text));
            if (style.color != null) {
                sb.append(",\"color\":").append(Json.quote(style.color));
            }
            sb.append(",\"bold\":").append(style.bold);
            sb.append(",\"italic\":").append(style.italic);
            sb.append(",\"underlined\":").append(style.underlined);
            sb.append(",\"strikethrough\":").append(style.strikethrough);
            sb.append(",\"obfuscated\":").append(style.obfuscated);
            return sb.append('}').toString();
        }
    }

    private static final class Style {
        String color;
        boolean bold;
        boolean italic;
        boolean underlined;
        boolean strikethrough;
        boolean obfuscated;

        Style copy() {
            Style s = new Style();
            s.color = color;
            s.bold = bold;
            s.italic = italic;
            s.underlined = underlined;
            s.strikethrough = strikethrough;
            s.obfuscated = obfuscated;
            return s;
        }

        Style withColor(String newColor) {
            Style s = copy();
            s.color = newColor;
            return s;
        }

        Style withDecoration(char code) {
            Style s = copy();
            switch (code) {
                case 'k' -> s.obfuscated = true;
                case 'l' -> s.bold = true;
                case 'm' -> s.strikethrough = true;
                case 'n' -> s.underlined = true;
                case 'o' -> s.italic = true;
                default -> {
                }
            }
            return s;
        }
    }
}
