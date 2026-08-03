package hu.ricsi.customdiscs;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import java.util.zip.CRC32;
import java.util.zip.Deflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Legenerálja a datapackot (jukebox_song felüldefiniálás) és a resource packot (a hangfájlok).
 */
final class PackBuilder {

    /** A zip-ben fix idopecset, hogy valtozatlan tartalom mellett a SHA-1 is valtozatlan legyen. */
    private static final long FIXED_TIME = 315532800000L; // 1980-01-01

    private static final List<String> AUDIO_EXTENSIONS =
            List.of("ogg", "mp3", "wav", "flac", "m4a", "aac", "opus", "webm", "mp4", "wma");

    /**
     * pack.mcmeta formatum. A 26.1-es sema: {@code "min_format": [major, minor], "max_format": major}.
     * A regi {@code pack_format} mezo 81 folott mar nem eleg, a szerver/kliens visszautasitja a csomagot.
     */
    record PackFormat(int major, int minor) {
    }

    record Entry(VanillaDiscs.Disc disc, String displayName, String sourceFile, Path ogg,
                 double length, int comparator, int channels) {
    }

    record Result(List<Entry> entries, List<String> warnings, Path zipFile, String sha1,
                  long zipSize, boolean datapackChanged, Path datapackDir) {
        boolean hasPack() {
            return zipFile != null && sha1 != null && !entries.isEmpty();
        }
    }

    private final JavaPlugin plugin;
    private final Path dataFolder;

    PackBuilder(JavaPlugin plugin) {
        this.plugin = plugin;
        this.dataFolder = plugin.getDataFolder().toPath();
    }

    Result build(Path datapackDir, PackFormat resourceFormat, PackFormat dataFormat) throws IOException {
        ConfigurationSection config = plugin.getConfig();
        List<String> warnings = new ArrayList<>();

        String namespace = sanitizeNamespace(config.getString("settings.namespace", "customdiscs"));
        boolean autoConvert = config.getBoolean("settings.auto-convert", true);
        boolean forceMono = config.getBoolean("settings.force-mono", true);
        boolean detectLength = config.getBoolean("settings.detect-length", true);
        double range = config.getDouble("settings.hearing-range", 64.0);

        Path songsDir = dataFolder.resolve("songs");
        Path cacheDir = dataFolder.resolve("cache");
        Files.createDirectories(songsDir);

        AudioConverter converter = new AudioConverter(plugin.getLogger(), cacheDir,
                config.getString("settings.ffmpeg", "auto"), config.getInt("settings.quality", 5));

        warnUnknownDiscKeys(config.getConfigurationSection("discs"), warnings);

        List<Entry> entries = new ArrayList<>();
        for (VanillaDiscs.Disc disc : VanillaDiscs.all().values()) {
            ConfigurationSection section = findSection(config.getConfigurationSection("discs"), disc);

            Path source = resolveSource(songsDir, disc, section, warnings);
            if (source == null) {
                continue;
            }

            Path ogg;
            int channels = -1;
            try {
                if (AudioConverter.isOgg(source)) {
                    OggInfo info = null;
                    try {
                        info = OggInfo.read(source);
                        channels = info.channels();
                    } catch (IOException e) {
                        warnings.add(disc.itemId() + ": az ogg fejlecet nem tudtam olvasni (" + e.getMessage() + ")");
                    }
                    boolean needsMono = forceMono && info != null && info.channels() != 1;
                    if (needsMono && autoConvert && converter.available()) {
                        ogg = converter.convert(source, disc.songId());
                        channels = 1;
                    } else {
                        if (needsMono) {
                            warnings.add(disc.itemId() + ": a fajl " + info.channels()
                                    + " csatornas - a Minecraft csak mono hangot tud terben lejatszani");
                        }
                        ogg = source;
                    }
                } else if (autoConvert) {
                    ogg = converter.convert(source, disc.songId());
                    channels = 1;
                } else {
                    warnings.add(disc.itemId() + ": " + source.getFileName()
                            + " nem .ogg, es az auto-convert ki van kapcsolva - kihagyva");
                    continue;
                }
            } catch (IOException e) {
                warnings.add(disc.itemId() + ": " + e.getMessage());
                continue;
            }

            double length = resolveLength(disc, section, ogg, detectLength, warnings);
            String name = resolveName(disc, section, source);
            int comparator = resolveComparator(disc, section);

            entries.add(new Entry(disc, name, source.getFileName().toString(), ogg, length, comparator, channels));
        }

        boolean datapackChanged = writeDatapack(datapackDir, entries, namespace, dataFormat, range);

        Path zipFile = dataFolder.resolve("CustomDiscs-ResourcePack.zip");
        String sha1 = null;
        long zipSize = 0;
        if (entries.isEmpty()) {
            Files.deleteIfExists(zipFile);
        } else {
            byte[] zip = buildResourcePack(entries, namespace, resourceFormat,
                    plugin.getConfig().getString("resource-pack.description", "CustomDiscs - sajat zenecedek"));
            sha1 = sha1(zip);
            zipSize = zip.length;
            if (!Files.isRegularFile(zipFile) || Files.size(zipFile) != zip.length
                    || !sha1.equals(sha1(Files.readAllBytes(zipFile)))) {
                Files.write(zipFile, zip);
            }
            if (zipSize > 200L * 1024 * 1024) {
                warnings.add("a resource pack " + (zipSize / 1024 / 1024)
                        + " MB - a kliensek nehezen toltik le, csokkentsd a settings.quality erteket");
            }
        }

        return new Result(entries, warnings, entries.isEmpty() ? null : zipFile, sha1, zipSize,
                datapackChanged, datapackDir);
    }

    // ---------------------------------------------------------------- config

    private void warnUnknownDiscKeys(ConfigurationSection discs, List<String> warnings) {
        if (discs == null) {
            return;
        }
        for (String key : discs.getKeys(false)) {
            if (VanillaDiscs.resolve(key) == null) {
                warnings.add("ismeretlen cede a configban: '" + key + "' - /customdiscs list mutatja a helyes neveket");
            }
        }
    }

    private ConfigurationSection findSection(ConfigurationSection discs, VanillaDiscs.Disc disc) {
        if (discs == null) {
            return null;
        }
        for (String key : discs.getKeys(false)) {
            VanillaDiscs.Disc resolved = VanillaDiscs.resolve(key);
            if (resolved != null && resolved.songId().equals(disc.songId())) {
                return discs.getConfigurationSection(key);
            }
        }
        return null;
    }

    private Path resolveSource(Path songsDir, VanillaDiscs.Disc disc, ConfigurationSection section,
                               List<String> warnings) {
        String configured = section == null ? null : section.getString("song");
        if (configured != null && !configured.isBlank()) {
            Path explicit = Path.of(configured);
            Path candidate = explicit.isAbsolute() ? explicit : songsDir.resolve(configured);
            if (Files.isRegularFile(candidate)) {
                return candidate;
            }
            warnings.add(disc.itemId() + ": a megadott fajl nem letezik -> " + candidate);
            return null;
        }

        // automatikus felismeres: songs/13.mp3, songs/music_disc_13.ogg, ...
        for (String base : List.of(disc.songId(), disc.itemId())) {
            for (String extension : AUDIO_EXTENSIONS) {
                Path candidate = songsDir.resolve(base + "." + extension);
                if (Files.isRegularFile(candidate)) {
                    return candidate;
                }
            }
        }
        return null;
    }

    private double resolveLength(VanillaDiscs.Disc disc, ConfigurationSection section, Path ogg,
                                 boolean detectLength, List<String> warnings) {
        Object raw = section == null ? null : section.get("length");
        if (raw instanceof Number number && number.doubleValue() > 0) {
            return number.doubleValue();
        }
        if (detectLength) {
            try {
                double seconds = OggInfo.read(ogg).seconds();
                if (seconds > 0.5) {
                    return Math.ceil(seconds);
                }
            } catch (IOException e) {
                warnings.add(disc.itemId() + ": a hosszt nem tudtam kiolvasni (" + e.getMessage()
                        + "), a vanilla erteket hasznalom");
            }
        }
        return disc.lengthSeconds();
    }

    private String resolveName(VanillaDiscs.Disc disc, ConfigurationSection section, Path source) {
        String configured = section == null ? null : section.getString("name");
        if (configured != null && !configured.isBlank()) {
            return configured;
        }
        String fileName = source.getFileName().toString();
        int dot = fileName.lastIndexOf('.');
        String base = dot > 0 ? fileName.substring(0, dot) : fileName;
        return base.replace('_', ' ').trim();
    }

    private int resolveComparator(VanillaDiscs.Disc disc, ConfigurationSection section) {
        Object raw = section == null ? null : section.get("comparator");
        if (raw instanceof Number number) {
            return Math.max(0, Math.min(15, number.intValue()));
        }
        return disc.comparatorOutput();
    }

    private String sanitizeNamespace(String raw) {
        String namespace = raw == null ? "" : raw.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_.-]", "");
        return namespace.isBlank() ? "customdiscs" : namespace;
    }

    // ---------------------------------------------------------------- datapack

    private boolean writeDatapack(Path datapackDir, List<Entry> entries, String namespace, PackFormat packFormat,
                                  double range) throws IOException {
        Map<String, byte[]> files = new LinkedHashMap<>();
        files.put("pack.mcmeta", mcmeta(packFormat,
                "CustomDiscs - sajat zenek a vanilla zenecedeken (a plugin generalja, ne szerkeszd)")
                .getBytes(StandardCharsets.UTF_8));

        for (Entry entry : entries) {
            String soundId = namespace + ":music_disc." + entry.disc().songId();
            String json = """
                    {
                      "comparator_output": %d,
                      "description": %s,
                      "length_in_seconds": %s,
                      "sound_event": {
                        "sound_id": "%s",
                        "range": %s
                      }
                    }
                    """.formatted(
                    entry.comparator(),
                    LegacyText.toComponentJson(entry.displayName()),
                    Json.number(entry.length()),
                    soundId,
                    Json.number(range));
            files.put("data/minecraft/jukebox_song/" + entry.disc().songId() + ".json",
                    json.getBytes(StandardCharsets.UTF_8));
        }

        return syncDirectory(datapackDir, files);
    }

    /** A generalt mappat pontosan a megadott tartalomra hozza; true, ha valtozott valami. */
    private boolean syncDirectory(Path root, Map<String, byte[]> files) throws IOException {
        boolean changed = false;
        Files.createDirectories(root);

        Set<Path> wanted = new HashSet<>();
        for (Map.Entry<String, byte[]> file : files.entrySet()) {
            Path target = root.resolve(file.getKey());
            wanted.add(target.normalize());
            Files.createDirectories(target.getParent());
            byte[] content = file.getValue();
            if (!Files.isRegularFile(target) || !java.util.Arrays.equals(Files.readAllBytes(target), content)) {
                Files.write(target, content);
                changed = true;
            }
        }

        List<Path> stale = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(root)) {
            walk.filter(Files::isRegularFile)
                    .filter(path -> !wanted.contains(path.normalize()))
                    .forEach(stale::add);
        }
        for (Path path : stale) {
            Files.deleteIfExists(path);
            changed = true;
        }

        // ures mappak eltakaritasa (a root marad)
        try (Stream<Path> walk = Files.walk(root)) {
            List<Path> dirs = walk.filter(Files::isDirectory)
                    .filter(path -> !path.equals(root))
                    .sorted(Comparator.comparingInt(Path::getNameCount).reversed())
                    .toList();
            for (Path dir : dirs) {
                try (Stream<Path> children = Files.list(dir)) {
                    if (children.findAny().isEmpty()) {
                        Files.deleteIfExists(dir);
                    }
                }
            }
        }
        return changed;
    }

    // ---------------------------------------------------------------- resource pack

    private byte[] buildResourcePack(List<Entry> entries, String namespace, PackFormat packFormat, String description)
            throws IOException {
        StringBuilder sounds = new StringBuilder("{\n");
        for (int i = 0; i < entries.size(); i++) {
            Entry entry = entries.get(i);
            sounds.append("  \"music_disc.").append(entry.disc().songId()).append("\": {\n")
                    .append("    \"sounds\": [\n")
                    .append("      { \"name\": \"").append(namespace).append(":records/")
                    .append(entry.disc().songId()).append("\", \"stream\": true }\n")
                    .append("    ]\n")
                    .append(i + 1 < entries.size() ? "  },\n" : "  }\n");
        }
        sounds.append("}\n");

        String mcmeta = mcmeta(packFormat, description);

        ByteArrayOutputStream buffer = new ByteArrayOutputStream(1 << 20);
        try (ZipOutputStream zip = new ZipOutputStream(buffer, StandardCharsets.UTF_8)) {
            zip.setLevel(Deflater.BEST_COMPRESSION);
            putText(zip, "pack.mcmeta", mcmeta);
            putText(zip, "assets/" + namespace + "/sounds.json", sounds.toString());

            // az ogg mar tomoritett, ujratomoriteni ertelmetlen
            zip.setLevel(Deflater.NO_COMPRESSION);
            for (Entry entry : entries) {
                putFile(zip, "assets/" + namespace + "/sounds/records/" + entry.disc().songId() + ".ogg", entry.ogg());
            }
        }
        return buffer.toByteArray();
    }

    /** Pontosan az a sema, amit a 26.1.2 vanilla csomagjai is hasznalnak. */
    private String mcmeta(PackFormat format, String description) {
        return """
                {
                  "pack": {
                    "description": %s,
                    "min_format": [%d, %d],
                    "max_format": %d
                  }
                }
                """.formatted(Json.quote(description), format.major(), format.minor(), format.major());
    }

    private void putText(ZipOutputStream zip, String path, String content) throws IOException {
        byte[] bytes = content.getBytes(StandardCharsets.UTF_8);
        ZipEntry entry = new ZipEntry(path);
        entry.setTime(FIXED_TIME);
        zip.putNextEntry(entry);
        zip.write(bytes);
        zip.closeEntry();
    }

    private void putFile(ZipOutputStream zip, String path, Path source) throws IOException {
        ZipEntry entry = new ZipEntry(path);
        entry.setTime(FIXED_TIME);
        entry.setMethod(ZipEntry.STORED);
        long size = Files.size(source);
        entry.setSize(size);
        entry.setCompressedSize(size);
        entry.setCrc(crc32(source));
        zip.putNextEntry(entry);
        try (InputStream in = Files.newInputStream(source)) {
            in.transferTo(zip);
        }
        zip.closeEntry();
    }

    private long crc32(Path file) throws IOException {
        CRC32 crc = new CRC32();
        byte[] buffer = new byte[64 * 1024];
        try (InputStream in = Files.newInputStream(file)) {
            int read;
            while ((read = in.read(buffer)) > 0) {
                crc.update(buffer, 0, read);
            }
        }
        return crc.getValue();
    }

    static String sha1(byte[] data) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-1").digest(data);
            StringBuilder sb = new StringBuilder(40);
            for (byte b : digest) {
                sb.append(Character.forDigit((b >> 4) & 0xF, 16)).append(Character.forDigit(b & 0xF, 16));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-1 nem elerheto", e);
        }
    }

    static byte[] hexToBytes(String hex) {
        byte[] out = new byte[hex.length() / 2];
        for (int i = 0; i < out.length; i++) {
            out[i] = (byte) Integer.parseInt(hex.substring(i * 2, i * 2 + 2), 16);
        }
        return out;
    }
}
