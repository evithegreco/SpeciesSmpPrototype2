package com.kodari.species;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerResourcePackStatusEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.util.Collections;
import java.util.Set;

public final class SpeciesPlugin extends JavaPlugin implements Listener {
    private YamlConfiguration species;
    private Storage storage;
    private Cinematics cinematics;
    private Abilities abilities;
    private SpeciesModels models;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        if (!new File(getDataFolder(), "species.yml").exists()) saveResource("species.yml", false);
        try {
            loadSpecies();
            storage = new Storage(this);
        } catch (Exception ex) {
            getLogger().severe("Could not load species data: " + ex.getMessage());
            Bukkit.getPluginManager().disablePlugin(this);
            return;
        }
        cinematics = new Cinematics(this, storage);
        abilities = new Abilities(this, storage, cinematics);
        models = new SpeciesModels(this, storage, cinematics);
        Bukkit.getPluginManager().registerEvents(this, this);
        Bukkit.getPluginManager().registerEvents(cinematics, this);
        Bukkit.getPluginManager().registerEvents(abilities, this);
        getCommand("species").setExecutor(new SpeciesCommand(this, storage, cinematics));
        Bukkit.getScheduler().runTaskTimer(this, abilities::tick, 20L, 20L);
        Bukkit.getScheduler().runTaskTimer(this, models::tick, 1L, 1L);
        for (Player player : Bukkit.getOnlinePlayers()) onPlayerReady(player);
    }

    @Override
    public void onDisable() {
        if (cinematics != null) cinematics.shutdown();
        if (models != null) models.shutdown();
    }

    public void loadSpecies() throws IOException, org.bukkit.configuration.InvalidConfigurationException {
        YamlConfiguration next = new YamlConfiguration();
        next.load(new File(getDataFolder(), "species.yml"));
        if (next.getConfigurationSection("species") == null) throw new IOException("species.yml has no species section");
        species = next;
    }

    public ConfigurationSection species(String id) {
        return id == null ? null : species.getConfigurationSection("species." + id);
    }

    public Set<String> speciesIds() {
        ConfigurationSection section = species.getConfigurationSection("species");
        return section == null ? Collections.emptySet() : section.getKeys(false);
    }

    public String displayName(String id) {
        ConfigurationSection section = species(id);
        return section == null ? id : section.getString("name", id);
    }

    public static String color(String text) {
        return ChatColor.translateAlternateColorCodes('&', text == null ? "" : text);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        onPlayerReady(event.getPlayer());
    }

    private void onPlayerReady(Player player) {
        cinematics.recover(player);
        storage.bind(player);
        cinematics.hideSessionsFrom(player);
        refreshAppearance(player);
        sendPack(player);
        Bukkit.getScheduler().runTaskLater(this, () -> {
            if (player.isOnline() && !storage.completed(player.getUniqueId())) {
                String id = storage.speciesOf(player);
                if (species(id) != null) cinematics.start(player, id, false);
            }
        }, 20L);
    }

    public void refreshAppearance(Player player) {
        if (models != null) models.refresh(player);
    }

    public void removeAppearance(Player player) {
        if (models != null) models.remove(player);
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent event) {
        Player player = event.getPlayer();
        Bukkit.getScheduler().runTaskLater(this, () -> refreshAppearance(player), 2L);
    }

    private void sendPack(Player player) {
        String url = getConfig().getString("resource-pack.url", "").trim();
        if (url.isEmpty()) return;
        String hash = getConfig().getString("resource-pack.sha1", "").trim();
        if (!hash.isEmpty() && !hash.matches("(?i)[0-9a-f]{40}")) {
            getLogger().warning("Resource pack SHA-1 must contain exactly 40 hexadecimal characters.");
            return;
        }
        byte[] digest = hash.isEmpty() ? null : java.util.HexFormat.of().parseHex(hash);
        player.setResourcePack(url, digest, "Species SMP resource pack", getConfig().getBoolean("resource-pack.required", false));
    }

    @EventHandler
    public void onPackStatus(PlayerResourcePackStatusEvent event) {
        String status = event.getStatus().name();
        if (status.equals("DECLINED") || status.equals("FAILED_DOWNLOAD") || status.equals("INVALID_URL") || status.equals("FAILED_RELOAD")) {
            event.getPlayer().sendMessage(color(getConfig().getString("resource-pack.failure-message")));
            getLogger().info(event.getPlayer().getName() + " resource pack status: " + status);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        cinematics.disconnect(event.getPlayer());
        removeAppearance(event.getPlayer());
        abilities.forget(event.getPlayer());
    }
}