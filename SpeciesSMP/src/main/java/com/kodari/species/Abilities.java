package com.kodari.species;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.SoundCategory;
import org.bukkit.block.Block;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Creeper;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityTargetLivingEntityEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class Abilities implements Listener {
    private final SpeciesPlugin plugin;
    private final Storage storage;
    private final Cinematics cinematics;
    private final Map<UUID, Map<String, Long>> cooldowns = new HashMap<>();
    private final Map<UUID, Map<String, Long>> weaknesses = new HashMap<>();

    public Abilities(SpeciesPlugin plugin, Storage storage, Cinematics cinematics) {
        this.plugin = plugin;
        this.storage = storage;
        this.cinematics = cinematics;
    }

    private ConfigurationSection definition(Player player) {
        if (cinematics.active(player) || !storage.completed(player.getUniqueId())) return null;
        return plugin.species(storage.speciesOf(player));
    }

    public void tick() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            ConfigurationSection def = definition(player);
            if (def == null || player.isDead()) continue;
            boolean inWater = player.isInWater();
            effects(player, def.getStringList("passive-effects"));
            effects(player, def.getStringList(inWater ? "water-effects" : "land-effects"));
            if (def.getBoolean("freeze-immune")) player.setFreezeTicks(0);
            if (def.getBoolean("heat.enabled") && player.getLocation().getBlock().getTemperature() >= def.getDouble("heat.temperature", 1.0)) {
                weakness(player, def, "heat");
            }
            boolean rain = player.getWorld().hasStorm() && player.getWorld().getHighestBlockYAt(player.getLocation()) <= player.getLocation().getBlockY();
            if (def.getBoolean("water-weakness.enabled") && (inWater || rain)) weakness(player, def, "water-weakness");
            String particle = def.getString("ambient-particle", "");
            if (!particle.isEmpty()) Compat.particle(particle).ifPresent(p -> player.getWorld().spawnParticle(p, player.getLocation().add(0, 1, 0), 25, 0.4, 0.8, 0.4, 0.4));
            if (def.getBoolean("repel-creepers")) {
                for (Entity entity : player.getNearbyEntities(6, 4, 6)) if (entity instanceof Creeper creeper) {
                    if (player.equals(creeper.getTarget())) creeper.setTarget(null);
                    Vector away = creeper.getLocation().toVector().subtract(player.getLocation().toVector()).setY(0);
                    if (away.lengthSquared() > 0.01 && away.lengthSquared() < 16) creeper.setVelocity(away.normalize().multiply(0.22).setY(0.1));
                }
            }
        }
    }

    private void weakness(Player player, ConfigurationSection def, String key) {
        long now = System.currentTimeMillis();
        Map<String, Long> timers = weaknesses.computeIfAbsent(player.getUniqueId(), ignored -> new HashMap<>());
        if (timers.getOrDefault(key, 0L) > now) return;
        timers.put(key, now + Math.max(1, def.getInt(key + ".interval-seconds", 5)) * 1000L);
        player.damage(Math.max(0, def.getDouble(key + ".damage", 1)));
    }

    private void effects(Player player, List<String> list) {
        for (String entry : list) {
            String[] parts = entry.split(":", 2);
            int amplifier = 0;
            if (parts.length > 1) {
                try { amplifier = Math.max(0, Integer.parseInt(parts[1])); }
                catch (NumberFormatException ignored) { continue; }
            }
            final int level = amplifier;
            Compat.potion(parts[0]).map(effect -> new org.bukkit.potion.PotionEffect(effect, 60, level)).ifPresent(player::addPotionEffect);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player player)) return;
        ConfigurationSection def = definition(player);
        if (def == null) return;
        if (event.getCause().name().equals("FREEZE") && def.getBoolean("freeze-immune")) event.setCancelled(true);
        if (event.getCause().name().equals("FALL")) event.setDamage(event.getDamage() * Math.max(0, def.getDouble("fall-multiplier", 1)));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onHurtSound(EntityDamageEvent event) {
        if (event.getEntity() instanceof Player player && event.getFinalDamage() > 0 && !cinematics.active(player)) {
            speciesSound(player, "hurt");
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeathSound(PlayerDeathEvent event) {
        speciesSound(event.getEntity(), "death");
    }

    private void speciesSound(Player player, String type) {
        String id = storage.speciesOf(player);
        ConfigurationSection def = plugin.species(id);
        if (def == null) return;
        String fallback = switch (id.toLowerCase(java.util.Locale.ROOT)) {
            case "polar_bear" -> "ENTITY_POLAR_BEAR_" + type.toUpperCase(java.util.Locale.ROOT);
            case "turtle" -> "ENTITY_TURTLE_" + type.toUpperCase(java.util.Locale.ROOT);
            case "enderman" -> "ENTITY_ENDERMAN_" + type.toUpperCase(java.util.Locale.ROOT);
            case "cat" -> "ENTITY_CAT_HURT";
            default -> "";
        };
        String sound = def.getString("sounds." + type, fallback);
        if (sound == null || sound.isBlank()) return;
        Compat.sound(sound).ifPresent(value -> player.getWorld().playSound(
                player.getLocation(), value, SoundCategory.PLAYERS,
                (float) Math.max(0, def.getDouble("sounds.volume", 1)),
                (float) Math.max(0.5, Math.min(2, def.getDouble("sounds.pitch", 1)))));
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onAttack(EntityDamageByEntityEvent event) {
        if (!(event.getDamager() instanceof Player player)) return;
        ConfigurationSection def = definition(player);
        if (def != null) event.setDamage(event.getDamage() * Math.max(0, def.getDouble("melee-multiplier", 1)));
    }

    @EventHandler(ignoreCancelled = true)
    public void onTarget(EntityTargetLivingEntityEvent event) {
        if (event.getEntity() instanceof Creeper && event.getTarget() instanceof Player player) {
            ConfigurationSection def = definition(player);
            if (def != null && def.getBoolean("repel-creepers")) event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        Player player = event.getPlayer();
        ConfigurationSection def = definition(player);
        if (def == null || !def.getBoolean("climb.enabled") || !player.isSneaking() || player.isOnGround()) return;
        Block feet = player.getLocation().getBlock();
        int[][] directions = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        for (int[] direction : directions) {
            Block adjacent = feet.getRelative(direction[0], 0, direction[1]);
            boolean allowed = def.getStringList("climb.blocks").stream().anyMatch(name -> Compat.material(name)
                    .map(material -> material == adjacent.getType()).orElse(false));
            if (allowed) {
                Vector velocity = player.getVelocity();
                velocity.setY(Math.max(velocity.getY(), def.getDouble("climb.speed", 0.18)));
                player.setVelocity(velocity);
                player.setFallDistance(0);
                return;
            }
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onSwap(PlayerSwapHandItemsEvent event) {
        Player player = event.getPlayer();
        ConfigurationSection def = definition(player);
        if (def == null) return;
        String slot = player.isSneaking() ? "secondary" : "primary";
        ConfigurationSection ability = def.getConfigurationSection(slot);
        if (ability == null) return;
        event.setCancelled(true);
        String key = storage.speciesOf(player) + ":" + slot;
        Map<String, Long> playerCooldowns = cooldowns.computeIfAbsent(player.getUniqueId(), ignored -> new HashMap<>());
        long now = System.currentTimeMillis();
        long remaining = playerCooldowns.getOrDefault(key, 0L) - now;
        if (remaining > 0) {
            player.sendMessage(SpeciesPlugin.color("&cAbility ready in " + ((remaining + 999) / 1000) + "s."));
            return;
        }
        if (!activate(player, ability)) return;
        playerCooldowns.put(key, now + Math.max(0, ability.getInt("cooldown-seconds", 0)) * 1000L);
        player.sendMessage(SpeciesPlugin.color("&b" + ability.getString("name", slot) + " activated."));
    }

    private boolean activate(Player player, ConfigurationSection ability) {
        String type = ability.getString("type", "").toLowerCase(java.util.Locale.ROOT);
        int duration = Math.max(1, ability.getInt("duration-seconds", 6)) * 20;
        int amplifier = Math.max(0, ability.getInt("amplifier", 0));
        switch (type) {
            case "rage" -> { effect(player, "STRENGTH", duration, amplifier); effect(player, "RESISTANCE", duration, 0); }
            case "endurance" -> { effect(player, "RESISTANCE", duration, amplifier); effect(player, "REGENERATION", duration, 0); player.setFreezeTicks(0); }
            case "defense" -> effect(player, "RESISTANCE", duration, amplifier);
            case "void_shift" -> { effect(player, "INVISIBILITY", duration, 0); effect(player, "SPEED", duration, amplifier); }
            case "reflexes" -> { effect(player, "SPEED", duration, amplifier); effect(player, "RESISTANCE", duration, 0); }
            case "water_dash" -> {
                if (!player.isInWater()) { player.sendMessage("You must be in water to use this ability."); return false; }
                player.setVelocity(player.getLocation().getDirection().normalize().multiply(ability.getDouble("power", 1.5)));
            }
            case "pounce" -> {
                Vector direction = player.getLocation().getDirection().normalize().multiply(ability.getDouble("power", 1.2));
                direction.setY(Math.max(0.5, direction.getY()));
                player.setVelocity(direction);
            }
            case "teleport" -> {
                Block target = player.getTargetBlockExact(Math.max(1, ability.getInt("range", 12)));
                if (target == null) { player.sendMessage("Aim at a nearby solid block."); return false; }
                Location dest = target.getLocation().add(0.5, 1, 0.5);
                dest.setYaw(player.getLocation().getYaw());
                dest.setPitch(player.getLocation().getPitch());
                if (!dest.getBlock().isPassable() || !dest.clone().add(0, 1, 0).getBlock().isPassable() || !dest.getWorld().getWorldBorder().isInside(dest)) {
                    player.sendMessage("That destination is not safe."); return false;
                }
                if (!player.teleport(dest)) return false;
            }
            default -> { player.sendMessage("This ability type is not available: " + type); return false; }
        }
        return true;
    }

    private void effect(Player player, String name, int duration, int amplifier) {
        Compat.potion(name).map(potion -> new org.bukkit.potion.PotionEffect(potion, duration, amplifier)).ifPresent(player::addPotionEffect);
    }

    public void forget(Player player) {
        cooldowns.remove(player.getUniqueId());
        weaknesses.remove(player.getUniqueId());
    }

    public static List<String> describe(ConfigurationSection def) {
        List<String> lines = new ArrayList<>();
        lines.add("Passive effects: " + (def.getStringList("passive-effects").isEmpty() ? "none" : String.join(", ", def.getStringList("passive-effects"))));
        if (!def.getStringList("water-effects").isEmpty()) lines.add("In water: " + String.join(", ", def.getStringList("water-effects")));
        if (!def.getStringList("land-effects").isEmpty()) lines.add("On land: " + String.join(", ", def.getStringList("land-effects")));
        lines.add("Fall damage multiplier: " + def.getDouble("fall-multiplier", 1) + "; melee multiplier: " + def.getDouble("melee-multiplier", 1));
        if (def.getBoolean("freeze-immune")) lines.add("Immune to freezing.");
        if (def.getBoolean("repel-creepers")) lines.add("Creepers avoid you.");
        if (def.getBoolean("climb.enabled")) lines.add("Sneak against configured blocks to climb.");
        if (def.getBoolean("heat.enabled")) lines.add("Weakness: heat (" + def.getDouble("heat.damage", 1) + " damage every " + def.getInt("heat.interval-seconds", 5) + "s).");
        if (def.getBoolean("water-weakness.enabled")) lines.add("Weakness: water and rain (" + def.getDouble("water-weakness.damage", 1) + " damage every " + def.getInt("water-weakness.interval-seconds", 3) + "s).");
        for (String slot : List.of("primary", "secondary")) {
            ConfigurationSection ability = def.getConfigurationSection(slot);
            if (ability != null) lines.add((slot.equals("primary") ? "Swap hands: " : "Sneak + swap hands: ") + ability.getString("name", slot) + " (" + ability.getInt("cooldown-seconds", 0) + "s cooldown)");
        }
        return lines;
    }
}