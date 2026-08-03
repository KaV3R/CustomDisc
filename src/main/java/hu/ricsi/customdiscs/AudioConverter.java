package hu.ricsi.customdiscs;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.logging.Logger;

/**
 * mp3/wav/flac/... -> mono Ogg Vorbis konvertalas ffmpeg-gel.
 * A Minecraft csak Ogg Vorbis-t tud lejatszani, es a tobbcsatornas (sztereo) hangot nem tudja
 * terben elhelyezni, ezert a jukebox-zenenek mono-nak kell lennie.
 */
final class AudioConverter {

    private final Logger logger;
    private final Path cacheDir;
    private final String ffmpegSetting;
    private final int quality;
    private String resolvedFfmpeg;
    private boolean resolveAttempted;

    AudioConverter(Logger logger, Path cacheDir, String ffmpegSetting, int quality) {
        this.logger = logger;
        this.cacheDir = cacheDir;
        this.ffmpegSetting = ffmpegSetting == null || ffmpegSetting.isBlank() ? "auto" : ffmpegSetting.trim();
        this.quality = Math.max(0, Math.min(10, quality));
    }

    boolean available() {
        return ffmpeg() != null;
    }

    String ffmpegPath() {
        return ffmpeg();
    }

    private String ffmpeg() {
        if (resolveAttempted) {
            return resolvedFfmpeg;
        }
        resolveAttempted = true;

        List<String> candidates = new ArrayList<>();
        if (!"auto".equalsIgnoreCase(ffmpegSetting)) {
            candidates.add(ffmpegSetting);
        } else {
            candidates.add("ffmpeg");
            candidates.add("C:\\ffmpeg\\bin\\ffmpeg.exe");
            candidates.add("/usr/bin/ffmpeg");
            candidates.add("/usr/local/bin/ffmpeg");
        }

        for (String candidate : candidates) {
            if (test(candidate)) {
                resolvedFfmpeg = candidate;
                logger.info("ffmpeg megtalalva: " + candidate);
                return resolvedFfmpeg;
            }
        }
        return null;
    }

    private boolean test(String path) {
        try {
            Process process = new ProcessBuilder(path, "-version")
                    .redirectErrorStream(true)
                    .start();
            process.getInputStream().readAllBytes();
            return process.waitFor(15, TimeUnit.SECONDS) && process.exitValue() == 0;
        } catch (IOException | InterruptedException e) {
            return false;
        }
    }

    /**
     * Atkonvertalja a forrast mono ogg-ra a cache mappaba. Ha a cache mar naprakesz, nem konvertal ujra.
     *
     * @return a kesz ogg utvonala
     */
    Path convert(Path source, String songId) throws IOException {
        String tool = ffmpeg();
        if (tool == null) {
            throw new IOException("nincs ffmpeg (allitsd be a settings.ffmpeg erteket, vagy adj meg .ogg fajlt)");
        }

        Files.createDirectories(cacheDir);
        Path target = cacheDir.resolve(songId + ".ogg");
        Path stamp = cacheDir.resolve(songId + ".source");

        String fingerprint = source.toAbsolutePath() + "|" + Files.size(source) + "|"
                + Files.getLastModifiedTime(source).toMillis() + "|mono|q" + quality;

        if (Files.isRegularFile(target) && Files.isRegularFile(stamp)
                && fingerprint.equals(Files.readString(stamp, StandardCharsets.UTF_8).trim())) {
            return target;
        }

        logger.info("Konvertalas: " + source.getFileName() + " -> " + target.getFileName() + " (mono Ogg Vorbis)");
        List<String> command = List.of(
                tool, "-hide_banner", "-loglevel", "error", "-y",
                "-i", source.toAbsolutePath().toString(),
                "-vn", "-map_metadata", "-1",
                "-ac", "1",
                "-ar", "44100",
                "-c:a", "libvorbis",
                "-q:a", String.valueOf(quality),
                target.toAbsolutePath().toString());

        Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        int exit;
        try {
            if (!process.waitFor(10, TimeUnit.MINUTES)) {
                process.destroyForcibly();
                throw new IOException("az ffmpeg 10 perc alatt sem vegzett");
            }
            exit = process.exitValue();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("a konvertalas megszakadt", e);
        }

        if (exit != 0 || !Files.isRegularFile(target)) {
            throw new IOException("ffmpeg hiba (exit " + exit + "): " + output.trim());
        }

        Files.writeString(stamp, fingerprint, StandardCharsets.UTF_8);
        return target;
    }

    static boolean isOgg(Path path) {
        return path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".ogg");
    }
}
