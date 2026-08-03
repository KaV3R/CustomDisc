package hu.ricsi.customdiscs;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

final class CustomDiscsCommand implements CommandExecutor, TabCompleter {

    private static final String PREFIX = ChatColor.DARK_AQUA + "[CustomDiscs] " + ChatColor.RESET;

    private final CustomDiscsPlugin plugin;

    CustomDiscsCommand(CustomDiscsPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String sub = args.length == 0 ? "help" : args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "reload" -> reload(sender);
            case "list" -> list(sender);
            case "pack" -> pack(sender);
            case "send" -> send(sender, args);
            default -> help(sender, label);
        }
        return true;
    }

    private void help(CommandSender sender, String label) {
        sender.sendMessage(PREFIX + ChatColor.GRAY + "Sajat zene minden zenecedere.");
        sender.sendMessage(ChatColor.AQUA + "/" + label + " list" + ChatColor.GRAY + " - cedek es a hozzajuk tartozo zenek");
        sender.sendMessage(ChatColor.AQUA + "/" + label + " reload" + ChatColor.GRAY + " - config + csomagok ujraepitese");
        sender.sendMessage(ChatColor.AQUA + "/" + label + " pack" + ChatColor.GRAY + " - a resource pack linkje es hash-e");
        sender.sendMessage(ChatColor.AQUA + "/" + label + " send [jatekos|*]" + ChatColor.GRAY + " - csomag ujrakuldese");
    }

    private void reload(CommandSender sender) {
        plugin.reloadConfig();
        try {
            PackBuilder.Result result = plugin.rebuild(false);
            sender.sendMessage(PREFIX + ChatColor.GREEN + "Kesz: " + result.entries().size()
                    + " cede kapott sajat zenet.");
            for (String warning : result.warnings()) {
                sender.sendMessage(PREFIX + ChatColor.YELLOW + warning);
            }
            if (result.datapackChanged()) {
                sender.sendMessage(PREFIX + ChatColor.YELLOW
                        + "A datapack valtozott: aki bent van, annak ujra be kell lepnie, hogy az uj zenet kapja.");
            }
            int sent = 0;
            for (Player player : Bukkit.getOnlinePlayers()) {
                plugin.sendPack(player);
                sent++;
            }
            if (sent > 0 && plugin.packAvailable()) {
                sender.sendMessage(PREFIX + ChatColor.GRAY + "Resource pack ujrakuldve " + sent + " jatekosnak.");
            }
        } catch (IOException e) {
            sender.sendMessage(PREFIX + ChatColor.RED + "Hiba: " + e.getMessage());
            plugin.getLogger().warning("reload hiba: " + e);
        }
    }

    private void list(CommandSender sender) {
        PackBuilder.Result result = plugin.lastBuild();
        sender.sendMessage(PREFIX + ChatColor.GRAY + "Zenecedek:");
        for (VanillaDiscs.Disc disc : VanillaDiscs.all().values()) {
            PackBuilder.Entry entry = result == null ? null : result.entries().stream()
                    .filter(candidate -> candidate.disc().songId().equals(disc.songId()))
                    .findFirst().orElse(null);

            if (entry == null) {
                sender.sendMessage(ChatColor.DARK_GRAY + "  " + disc.itemId() + ChatColor.GRAY + " - vanilla ("
                        + disc.vanillaTitle() + ")");
            } else {
                sender.sendMessage(ChatColor.GREEN + "  " + disc.itemId() + ChatColor.GRAY + " -> "
                        + ChatColor.WHITE + ChatColor.translateAlternateColorCodes('&', entry.displayName())
                        + ChatColor.GRAY + " [" + entry.sourceFile() + ", "
                        + CustomDiscsPlugin.formatTime(entry.length()) + "]");
            }
        }
    }

    private void pack(CommandSender sender) {
        PackBuilder.Result result = plugin.lastBuild();
        if (result == null || !result.hasPack()) {
            sender.sendMessage(PREFIX + ChatColor.YELLOW + "Meg nincs resource pack - tegyel zenet a songs mappaba.");
            return;
        }
        sender.sendMessage(PREFIX + ChatColor.GRAY + "URL: " + ChatColor.WHITE + plugin.packUrl());
        sender.sendMessage(ChatColor.GRAY + "  SHA-1: " + ChatColor.WHITE + result.sha1());
        sender.sendMessage(ChatColor.GRAY + "  Meret: " + ChatColor.WHITE + (result.zipSize() / 1024) + " kB");
        sender.sendMessage(ChatColor.GRAY + "  Fajl: " + ChatColor.WHITE + result.zipFile());
        sender.sendMessage(ChatColor.GRAY + "  Datapack: " + ChatColor.WHITE + result.datapackDir());
    }

    private void send(CommandSender sender, String[] args) {
        if (!plugin.packAvailable()) {
            sender.sendMessage(PREFIX + ChatColor.YELLOW + "Nincs kikuldheto resource pack.");
            return;
        }
        if (args.length >= 2 && !"*".equals(args[1])) {
            Player target = Bukkit.getPlayerExact(args[1]);
            if (target == null) {
                sender.sendMessage(PREFIX + ChatColor.RED + "Nincs ilyen jatekos: " + args[1]);
                return;
            }
            plugin.sendPack(target);
            sender.sendMessage(PREFIX + ChatColor.GREEN + "Elkuldve: " + target.getName());
            return;
        }
        int count = 0;
        for (Player player : Bukkit.getOnlinePlayers()) {
            plugin.sendPack(player);
            count++;
        }
        sender.sendMessage(PREFIX + ChatColor.GREEN + "Elkuldve " + count + " jatekosnak.");
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> options = new ArrayList<>();
        if (args.length == 1) {
            for (String sub : List.of("list", "reload", "pack", "send")) {
                if (sub.startsWith(args[0].toLowerCase(Locale.ROOT))) {
                    options.add(sub);
                }
            }
        } else if (args.length == 2 && "send".equalsIgnoreCase(args[0])) {
            options.add("*");
            for (Player player : Bukkit.getOnlinePlayers()) {
                if (player.getName().toLowerCase(Locale.ROOT).startsWith(args[1].toLowerCase(Locale.ROOT))) {
                    options.add(player.getName());
                }
            }
        }
        return options;
    }
}
