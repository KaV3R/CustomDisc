package hu.ricsi.customdiscs;

import org.bukkit.Bukkit;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerResourcePackStatusEvent;
import org.bukkit.entity.Player;
import org.bukkit.packs.DataPack;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.logging.Level;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * CustomDiscs - minden vanilla zenecedehez sajat zene.
 *
 * <p>A mukodes lelke nem a plugin kodja, hanem ket generalt csomag:
 * <ul>
 *   <li>datapack: felulirja a {@code minecraft:jukebox_song/&lt;id&gt;} bejegyzest, hogy az a sajat
 *       hangunkra, sajat hosszra es sajat nevre mutasson - a jukebox onnantol vanillaként mukodik;</li>
 *   <li>resource pack: a kliens csak olyan hangot tud lejatszani, ami nala megvan.</li>
 * </ul>
 */
public final class CustomDiscsPlugin extends JavaPlugin implements Listener {

    private static final UUID PACK_ID = UUID.nameUUIDFromBytes("CustomDiscs".getBytes(StandardCharsets.UTF_8));

    private final PackServer packServer = new PackServer(getLogger());
    private PackBuilder.Result lastBuild;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        getServer().getPluginManager().registerEvents(this, this);

        CustomDiscsCommand command = new CustomDiscsCommand(this);
        if (getCommand("customdiscs") != null) {
            getCommand("customdiscs").setExecutor(command);
            getCommand("customdiscs").setTabCompleter(command);
        }

        try {
            rebuild(true);
        } catch (IOException e) {
            getLogger().log(Level.SEVERE, "A csomagok generalasa nem sikerult", e);
        }
    }

    @Override
    public void onDisable() {
        packServer.stop();
    }

    // ------------------------------------------------------------------ build

    /**
     * Ujragyartja a datapackot es a resource packot, majd frissiti a HTTP kiszolgalot.
     *
     * @param startup true, ha a szerver indulasakor futunk (ilyenkor a datapack ujratoltese kesobb tortenik)
     */
    PackBuilder.Result rebuild(boolean startup) throws IOException {
        int[] detected = detectPackFormats();
        PackBuilder.PackFormat resourceFormat = resolveFormat("settings.resource-pack-format",
                new PackBuilder.PackFormat(detected[0], detected[1]));
        PackBuilder.PackFormat dataFormat = resolveFormat("settings.datapack-format",
                new PackBuilder.PackFormat(detected[2], detected[3]));
        getLogger().info("Pack formatumok: resource=" + resourceFormat.major() + "." + resourceFormat.minor()
                + ", data=" + dataFormat.major() + "." + dataFormat.minor());

        PackBuilder.Result result = new PackBuilder(this).build(datapackFolder(), resourceFormat, dataFormat);
        lastBuild = result;

        for (String warning : result.warnings()) {
            getLogger().warning(warning);
        }

        if (result.entries().isEmpty()) {
            getLogger().info("Egyetlen cedehez sincs zene beallitva. Tegyel hangfajlokat ide: "
                    + getDataFolder().toPath().resolve("songs") + " (pl. 13.mp3, pigstep.mp3), majd /customdiscs reload");
            packServer.setPayload(null, null);
            packServer.stop();
            return result;
        }

        getLogger().info(result.entries().size() + " cedehez van sajat zene:");
        for (PackBuilder.Entry entry : result.entries()) {
            getLogger().info("  " + entry.disc().itemId() + " -> " + entry.sourceFile()
                    + " (" + formatTime(entry.length()) + ")");
        }

        startHttpServerIfNeeded(result);

        if (result.datapackChanged()) {
            if (startup) {
                getLogger().info("A datapack most jott letre/valtozott, ujratoltom.");
                Bukkit.getScheduler().runTask(this, () -> {
                    Bukkit.reloadData();
                    reportDatapackState();
                });
            } else {
                Bukkit.reloadData();
                reportDatapackState();
            }
        } else {
            reportDatapackState();
        }
        return result;
    }

    /** Kimondja a logban, hogy a datapack tenylegesen aktiv-e - igy nem kell talalgatni, ha nem szol a zene. */
    private void reportDatapackState() {
        try {
            DataPack pack = Bukkit.getDataPackManager().getDataPacks().stream()
                    .filter(candidate -> candidate.getKey().getKey().toLowerCase(java.util.Locale.ROOT)
                            .contains("customdiscs"))
                    .findFirst().orElse(null);

            if (pack == null) {
                getLogger().warning("A CustomDiscs datapack nem latszik a szerveren! Vart hely: " + datapackFolder());
                return;
            }
            if (!pack.isEnabled()) {
                getLogger().warning("A CustomDiscs datapack letezik, de KI VAN KAPCSOLVA. Kapcsold be: /datapack enable \""
                        + pack.getKey().getKey() + "\"");
                return;
            }
            if (pack.getCompatibility() != DataPack.Compatibility.COMPATIBLE) {
                getLogger().warning("A CustomDiscs datapack formatuma nem kompatibilis ("
                        + pack.getCompatibility() + ") - allitsd be a settings.datapack-format erteket.");
                return;
            }
            getLogger().info("A CustomDiscs datapack aktiv. Aki bent van a szerveren, annak ujra be kell lepnie.");
        } catch (Exception e) {
            getLogger().warning("A datapack allapotat nem tudtam ellenorizni: " + e);
        }
    }

    private void startHttpServerIfNeeded(PackBuilder.Result result) {
        if (!"host".equalsIgnoreCase(getConfig().getString("resource-pack.mode", "host"))) {
            packServer.stop();
            return;
        }
        try {
            byte[] data = Files.readAllBytes(result.zipFile());
            packServer.setPayload(data, result.sha1());
            int port = getConfig().getInt("resource-pack.port", 8123);
            if (!packServer.running() || packServer.port() != port) {
                packServer.start(getConfig().getString("resource-pack.bind", "0.0.0.0"), port);
            }
            getLogger().info("Resource pack: " + packUrl() + " (" + (result.zipSize() / 1024) + " kB)");
        } catch (IOException e) {
            getLogger().log(Level.SEVERE, "A resource pack HTTP kiszolgalo nem indult el", e);
        }
    }

    Path datapackFolder() {
        String configured = getConfig().getString("settings.datapack-folder", "");
        if (configured != null && !configured.isBlank()) {
            return Path.of(configured);
        }
        List<org.bukkit.World> worlds = Bukkit.getWorlds();
        Path worldFolder = worlds.isEmpty()
                // plugins/CustomDiscs -> szerver gyoker; ilyenkor a level-name defaultra tippelunk
                ? getDataFolder().toPath().toAbsolutePath().getParent().getParent().resolve("world")
                : worlds.get(0).getWorldFolder().toPath();
        return worldFolder.resolve("datapacks").resolve("CustomDiscs");
    }

    /** Configbol olvasott formatum ("auto", "84" vagy "84.0"), kulonben a szerverbol felismert ertek. */
    private PackBuilder.PackFormat resolveFormat(String path, PackBuilder.PackFormat detected) {
        String raw = getConfig().getString(path, "auto");
        if (raw != null) {
            Matcher matcher = Pattern.compile("^\\s*(\\d+)(?:\\.(\\d+))?\\s*$").matcher(raw);
            if (matcher.matches()) {
                int major = Integer.parseInt(matcher.group(1));
                int minor = matcher.group(2) == null ? 0 : Integer.parseInt(matcher.group(2));
                return new PackBuilder.PackFormat(major, minor);
            }
        }
        return detected;
    }

    /**
     * A szerver jar version.json-jabol olvassa ki a pack formatumokat, igy egy kesobbi
     * Minecraft verzio utan sem kell kezzel allitani.
     *
     * @return {resource_major, resource_minor, data_major, data_minor}
     */
    private int[] detectPackFormats() {
        int[] fallback = {84, 0, 101, 1};
        try (InputStream in = Bukkit.getServer().getClass().getClassLoader().getResourceAsStream("version.json")) {
            if (in == null) {
                return fallback;
            }
            String json = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            return new int[]{
                    extractInt(json, "resource_major", fallback[0]),
                    extractInt(json, "resource_minor", fallback[1]),
                    extractInt(json, "data_major", fallback[2]),
                    extractInt(json, "data_minor", fallback[3])
            };
        } catch (Exception e) {
            getLogger().warning("A version.json nem olvashato, a beepitett pack formatumokat hasznalom: "
                    + e.getMessage());
            return fallback;
        }
    }

    private static int extractInt(String json, String key, int fallback) {
        Matcher matcher = Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:\\s*(\\d+)").matcher(json);
        return matcher.find() ? Integer.parseInt(matcher.group(1)) : fallback;
    }

    // ------------------------------------------------------------------ resource pack kikuldes

    String packUrl() {
        if (!"host".equalsIgnoreCase(getConfig().getString("resource-pack.mode", "host"))) {
            return getConfig().getString("resource-pack.url", "");
        }
        String configured = getConfig().getString("resource-pack.public-address", "auto");
        String host;
        if (configured == null || configured.isBlank() || "auto".equalsIgnoreCase(configured)) {
            String serverIp = Bukkit.getIp();
            host = serverIp != null && !serverIp.isBlank() ? serverIp : PackServer.detectLocalAddress();
        } else {
            host = configured.trim();
        }
        return packServer.url(host);
    }

    boolean packAvailable() {
        return lastBuild != null && lastBuild.hasPack() && !packUrl().isBlank();
    }

    void sendPack(Player player) {
        if (!packAvailable()) {
            return;
        }
        String url = packUrl();
        String prompt = LegacyText.toLegacy(getConfig().getString("resource-pack.prompt",
                "&eA sajat zenek lejatszasahoz fogadd el ezt a csomagot."));
        boolean force = getConfig().getBoolean("resource-pack.force", false);
        try {
            player.removeResourcePack(PACK_ID);
        } catch (Exception ignored) {
            // ha meg nem volt kikuldve, nincs mit eltavolitani
        }
        player.addResourcePack(PACK_ID, url, PackBuilder.hexToBytes(lastBuild.sha1()), prompt, force);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        if (getConfig().getBoolean("resource-pack.send-on-join", true)) {
            sendPack(event.getPlayer());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPackStatus(PlayerResourcePackStatusEvent event) {
        if (!getConfig().getBoolean("resource-pack.log-status", true)) {
            return;
        }
        String status = event.getStatus().name();
        switch (status) {
            case "DECLINED" -> getLogger().info(event.getPlayer().getName()
                    + " elutasitotta a resource packot - nala a vanilla zenek szolnak majd.");
            case "FAILED_DOWNLOAD", "INVALID_URL", "FAILED_RELOAD" -> getLogger().warning(
                    event.getPlayer().getName() + ": resource pack hiba (" + status
                            + "). Ellenorizd, hogy a kliens eleri ezt a linket: " + packUrl());
            default -> {
                // SUCCESSFULLY_LOADED / ACCEPTED / DOWNLOADED - nem kell logolni
            }
        }
    }

    // ------------------------------------------------------------------ segedek

    PackBuilder.Result lastBuild() {
        return lastBuild;
    }

    static String formatTime(double seconds) {
        int total = (int) Math.round(seconds);
        return String.format("%d:%02d", total / 60, total % 60);
    }
}
