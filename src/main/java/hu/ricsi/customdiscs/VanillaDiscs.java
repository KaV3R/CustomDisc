package hu.ricsi.customdiscs;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * A 26.1.2-ben letezo osszes zenecede.
 * A comparator/length ertekek a szerver jar data/minecraft/jukebox_song/*.json fajljaibol jonnek,
 * ezek a default ertekek, ha a config nem ir felul semmit.
 */
final class VanillaDiscs {

    record Disc(String songId, String itemId, int comparatorOutput, double lengthSeconds, String vanillaTitle) {
    }

    private static final Map<String, Disc> BY_SONG_ID = new LinkedHashMap<>();

    private VanillaDiscs() {
    }

    private static void add(String songId, int comparator, double length, String title) {
        BY_SONG_ID.put(songId, new Disc(songId, "music_disc_" + songId, comparator, length, title));
    }

    static {
        add("13", 1, 178.0, "C418 - 13");
        add("cat", 2, 185.0, "C418 - cat");
        add("blocks", 3, 345.0, "C418 - blocks");
        add("chirp", 4, 185.0, "C418 - chirp");
        add("far", 5, 174.0, "C418 - far");
        add("mall", 6, 197.0, "C418 - mall");
        add("mellohi", 7, 96.0, "C418 - mellohi");
        add("stal", 8, 150.0, "C418 - stal");
        add("strad", 9, 188.0, "C418 - strad");
        add("ward", 10, 251.0, "C418 - ward");
        add("11", 11, 71.0, "C418 - 11");
        add("wait", 12, 238.0, "C418 - wait");
        add("pigstep", 13, 149.0, "Lena Raine - Pigstep");
        add("otherside", 14, 195.0, "Lena Raine - otherside");
        add("5", 15, 178.0, "Samuel Aberg - 5");
        add("relic", 14, 218.0, "Aaron Cherof - Relic");
        add("creator", 12, 176.0, "Lena Raine - Creator");
        add("creator_music_box", 11, 73.0, "Lena Raine - Creator (Music Box)");
        add("precipice", 13, 299.0, "Aaron Cherof - Precipice");
        add("tears", 10, 175.0, "Amos Roddy - Tears");
        add("lava_chicken", 9, 134.0, "Hyper Potions - Lava Chicken");
    }

    static Map<String, Disc> all() {
        return BY_SONG_ID;
    }

    /**
     * Elfogadja a "music_disc_13", "minecraft:music_disc_13", "13" es "MUSIC_DISC_13" formakat is,
     * hogy a configban ne lehessen elirni.
     */
    static Disc resolve(String rawKey) {
        if (rawKey == null) {
            return null;
        }
        String key = rawKey.trim().toLowerCase(Locale.ROOT);
        int colon = key.indexOf(':');
        if (colon >= 0) {
            key = key.substring(colon + 1);
        }
        if (key.startsWith("music_disc_")) {
            key = key.substring("music_disc_".length());
        }
        return BY_SONG_ID.get(key);
    }
}
