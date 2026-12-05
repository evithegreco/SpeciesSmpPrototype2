package com.kodari.species;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.io.File;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

public final class Storage {
    private final SpeciesPlugin plugin;
    private final File file;
    private final YamlConfiguration data = new YamlConfiguration();

    public Storage(SpeciesPlugin plugin) throws Exception {
        this.plugin = plugin;
        file = new File(plugin.getDataFolder(), "data.yml");
        if (file.exists()) {
            data.load(file);
        } else {
            setAssignment("EvinityTV", "polar_bear", null);
            setAssignment("Roki_YT", "turtle", null);
            setAssignment("StillBills", "enderman", null);
            save();
        }
    }

    private String key(String name) {
        return name.toLowerCase(Locale.ROOT);
    }

    private String recordForUuid(UUID uuid) {
        ConfigurationSection section = data.getConfigurationSection("assignments");
        if (section == null) return null;
        for (String name : section.getKeys(false)) {
            if (uuid.toString().equals(data.getString("assignments." + name + ".uuid"))) return name;
        }
        return null;
    }

    public void bind(Player player) {
        String name = key(player.getName());
        String existing = recordForUuid(player.getUniqueId());
        if (existing != null && !existing.equals(name)) {
            if (data.contains("assignments." + name)) {
                plugin.getLogger().warning("Cannot rename assignment for " + player.getName() + ": username is already assigned.");
                return;
            }
            String species = data.getString("assignments." + existing + ".species");
            data.set("assignments." + existing, null);
            setAssignment(player.getName(), species, player.getUniqueId());
            save();
        } else if (data.contains("assignments." + name)) {
            String oldUuid = data.getString("assignments." + name + ".uuid");
            if (oldUuid == null || oldUuid.equals(player.getUniqueId().toString())) {
                data.set("assignments." + name + ".uuid", player.getUniqueId().toString());
                data.set("assignments." + name + ".name", player.getName());
                save();
            }
        }
    }

    public String speciesOf(Player player) {
        String record = recordForUuid(player.getUniqueId());
        if (record != null) return data.getString("assignments." + record + ".species");
        String path = "assignments." + key(player.getName());
        String uuid = data.getString(path + ".uuid");
        return uuid == null ? data.getString(path + ".species") : null;
    }

    public String speciesOfName(String name) {
        return data.getString("assignments." + key(name) + ".species");
    }

    public void assign(String name, String species, Player online) {
        if (online != null) {
            String previous = recordForUuid(online.getUniqueId());
            if (previous != null && !previous.equals(key(name))) data.set("assignments." + previous, null);
        }
        String path = "assignments." + key(name);
        String uuid = online == null ? data.getString(path + ".uuid") : online.getUniqueId().toString();
        data.set(path + ".name", name);
        data.set(path + ".species", species);
        data.set(path + ".uuid", uuid);
        save();
    }

    private void setAssignment(String name, String species, UUID uuid) {
        String path = "assignments." + key(name);
        data.set(path + ".name", name);
        data.set(path + ".species", species);
        if (uuid != null) data.set(path + ".uuid", uuid.toString());
    }

    public boolean remove(String name) {
        String path = "assignments." + key(name);
        if (!data.contains(path)) return false;
        data.set(path, null);
        save();
        return true;
    }

    public List<String> members(String species) {
        List<String> members = new ArrayList<>();
        ConfigurationSection section = data.getConfigurationSection("assignments");
        if (section != null) for (String key : section.getKeys(false)) {
            if (species.equalsIgnoreCase(section.getString(key + ".species", ""))) {
                members.add(section.getString(key + ".name", key));
            }
        }
        members.sort(String.CASE_INSENSITIVE_ORDER);
        return members;
    }

    public boolean completed(UUID uuid) {
        return data.getBoolean("completed." + uuid, false);
    }

    public void completeAndClear(UUID uuid) {
        data.set("completed." + uuid, true);
        data.set("sessions." + uuid, null);
        save();
    }

    public ConfigurationSection session(UUID uuid) {
        return data.getConfigurationSection("sessions." + uuid);
    }

    public void saveSession(Player player) {
        String path = "sessions." + player.getUniqueId();
        org.bukkit.Location loc = player.getLocation();
        data.set(path + ".world", loc.getWorld().getUID().toString());
        data.set(path + ".x", loc.getX());
        data.set(path + ".y", loc.getY());
        data.set(path + ".z", loc.getZ());
        data.set(path + ".yaw", loc.getYaw());
        data.set(path + ".pitch", loc.getPitch());
        data.set(path + ".allow-flight", player.getAllowFlight());
        data.set(path + ".flying", player.isFlying());
        data.set(path + ".gravity", player.hasGravity());
        data.set(path + ".game-mode", player.getGameMode().name());
        if (player.getGameMode() == org.bukkit.GameMode.SPECTATOR && player.getSpectatorTarget() != null) {
            data.set(path + ".spectator-target", player.getSpectatorTarget().getUniqueId().toString());
        }
        save();
    }

    public void clearSession(UUID uuid) {
        data.set("sessions." + uuid, null);
        save();
    }

    private void save() {
        try {
            Files.createDirectories(file.toPath().getParent());
            File temporary = new File(file.getParentFile(), "data.yml.tmp");
            data.save(temporary);
            try {
                Files.move(temporary.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException ex) {
                Files.move(temporary.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException ex) {
            plugin.getLogger().severe("Failed to save Species SMP data: " + ex.getMessage());
            throw new IllegalStateException("Species data could not be saved", ex);
        }
    }
}