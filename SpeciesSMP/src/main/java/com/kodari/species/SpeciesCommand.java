package com.kodari.species;

import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Locale;

public final class SpeciesCommand implements CommandExecutor {
    private final SpeciesPlugin plugin;
    private final Storage storage;
    private final Cinematics cinematics;

    public SpeciesCommand(SpeciesPlugin plugin, Storage storage, Cinematics cinematics) {
        this.plugin = plugin;
        this.storage = storage;
        this.cinematics = cinematics;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission("species.admin")) {
            sender.sendMessage(SpeciesPlugin.color("&cYou do not have permission."));
            return true;
        }
        if (args.length == 0 || args[0].equalsIgnoreCase("help")) {
            sender.sendMessage(SpeciesPlugin.color("&b/species assign|change <player> <species> &7- Set an assignment"));
            sender.sendMessage(SpeciesPlugin.color("&b/species remove|check <player> &7- Remove or inspect"));
            sender.sendMessage(SpeciesPlugin.color("&b/species list|members <species>|info <species>"));
            sender.sendMessage(SpeciesPlugin.color("&b/species cutscene preview <species> &7- Preview an introduction"));
            sender.sendMessage(SpeciesPlugin.color("&b/species reload"));
            return true;
        }
        String action = args[0].toLowerCase(Locale.ROOT);
        switch (action) {
            case "assign", "change" -> {
                if (args.length != 3 || !args[1].matches("[A-Za-z0-9_]{1,16}")) {
                    sender.sendMessage("Usage: /species " + action + " <player> <species>");
                    return true;
                }
                String id = args[2].toLowerCase(Locale.ROOT);
                if (plugin.species(id) == null) {
                    sender.sendMessage("Unknown species: " + id);
                    return true;
                }
                String old = storage.speciesOfName(args[1]);
                if (action.equals("assign") && old != null) {
                    sender.sendMessage("Player already assigned; use /species change.");
                    return true;
                }
                if (action.equals("change") && old == null) {
                    sender.sendMessage("Player is not assigned; use /species assign.");
                    return true;
                }
                Player online = online(args[1]);
                storage.assign(online == null ? args[1] : online.getName(), id, online);
                if (online != null) plugin.refreshAppearance(online);
                sender.sendMessage("Assigned " + args[1] + " to " + plugin.displayName(id) + ".");
                if (online != null && !storage.completed(online.getUniqueId()) && !cinematics.active(online)) {
                    cinematics.start(online, id, false);
                }
            }
            case "remove" -> {
                if (args.length != 2) sender.sendMessage("Usage: /species remove <player>");
                else {
                    boolean removed = storage.remove(args[1]);
                    Player player = online(args[1]);
                    if (removed && player != null) plugin.refreshAppearance(player);
                    sender.sendMessage(removed ? "Assignment removed." : "Player is not assigned.");
                }
            }
            case "check" -> {
                if (args.length != 2) sender.sendMessage("Usage: /species check <player>");
                else {
                    String id = storage.speciesOfName(args[1]);
                    sender.sendMessage(args[1] + ": " + (id == null ? "Unassigned" : plugin.displayName(id)));
                }
            }
            case "list" -> {
                sender.sendMessage(SpeciesPlugin.color("&b&lSPECIES SMP — SPECIES REGISTRY"));
                for (String id : plugin.speciesIds()) showMembers(sender, id);
            }
            case "members" -> {
                if (args.length != 2 || plugin.species(args[1].toLowerCase(Locale.ROOT)) == null) sender.sendMessage("Usage: /species members <species>");
                else showMembers(sender, args[1].toLowerCase(Locale.ROOT));
            }
            case "info" -> {
                if (args.length != 2) {
                    sender.sendMessage("Usage: /species info <species>");
                    return true;
                }
                String id = args[1].toLowerCase(Locale.ROOT);
                ConfigurationSection def = plugin.species(id);
                if (def == null) sender.sendMessage("Unknown species: " + id);
                else {
                    sender.sendMessage(SpeciesPlugin.color("&b" + def.getString("name", id) + " &7(" + id + ")"));
                    sender.sendMessage(def.getString("description", ""));
                    for (String line : Abilities.describe(def)) sender.sendMessage(line);
                }
            }
            case "cutscene" -> {
                if (!(sender instanceof Player player) || args.length != 3 || !args[1].equalsIgnoreCase("preview")) {
                    sender.sendMessage("Usage: /species cutscene preview <species> (players only)");
                    return true;
                }
                String id = args[2].toLowerCase(Locale.ROOT);
                if (plugin.species(id) == null) sender.sendMessage("Unknown species: " + id);
                else if (!cinematics.start(player, id, true)) sender.sendMessage("An introduction is already running.");
            }
            case "reload" -> {
                try {
                    plugin.loadSpecies();
                    plugin.reloadConfig();
                    for (Player player : Bukkit.getOnlinePlayers()) plugin.refreshAppearance(player);
                    sender.sendMessage("Species and configuration reloaded.");
                } catch (Exception ex) {
                    sender.sendMessage("Reload failed: " + ex.getMessage());
                }
            }
            default -> sender.sendMessage("Unknown subcommand. Use /species help.");
        }
        return true;
    }

    private Player online(String name) {
        for (Player player : Bukkit.getOnlinePlayers()) if (player.getName().equalsIgnoreCase(name)) return player;
        return null;
    }

    private void showMembers(CommandSender sender, String id) {
        List<String> members = storage.members(id);
        sender.sendMessage(SpeciesPlugin.color("&b" + plugin.displayName(id).toUpperCase(Locale.ROOT)));
        if (members.isEmpty()) sender.sendMessage("- No assigned players");
        else for (String member : members) sender.sendMessage("- " + member);
    }
}