package com.kodari.species;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Draws species ears, tails and shells with vanilla block display entities.
 * No resource pack and no extra plugins are needed.
 */
public final class SpeciesModels {
    /** Height (relative to the player's feet) that head parts are measured from. */
    private static final float NECK = 1.4f;
    private static final Method BODY_YAW = findBodyYaw();

    private static final class Part {
        BlockDisplay display;
        boolean head;
        Vector3f center, size, pivot;
        float axisX, axisY, axisZ;
        float swing, period, phase;
        boolean applied;
    }

    private final SpeciesPlugin plugin;
    private final Storage storage;
    private final Cinematics cinematics;
    private final Map<UUID, List<Part>> active = new HashMap<>();

    public SpeciesModels(SpeciesPlugin plugin, Storage storage, Cinematics cinematics) {
        this.plugin = plugin;
        this.storage = storage;
        this.cinematics = cinematics;
    }

    private static Method findBodyYaw() {
        try {
            return Player.class.getMethod("getBodyYaw");
        } catch (NoSuchMethodException ex) {
            return null;
        }
    }

    private static float bodyYaw(Player player) {
        if (BODY_YAW != null) {
            try {
                return ((Number) BODY_YAW.invoke(player)).floatValue();
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                // fall through
            }
        }
        return player.getLocation().getYaw();
    }

    public void remove(Player player) {
        removeParts(player.getUniqueId());
    }

    private void removeParts(UUID uuid) {
        List<Part> parts = active.remove(uuid);
        if (parts == null) return;
        for (Part part : parts) if (part.display != null) part.display.remove();
    }

    public void refresh(Player player) {
        remove(player);
        if (!player.isOnline() || player.isDead() || cinematics.active(player)
                || !storage.completed(player.getUniqueId())) return;
        ConfigurationSection definition = plugin.species(storage.speciesOf(player));
        if (definition == null) return;
        List<Map<?, ?>> entries = definition.getMapList("parts");
        if (entries.isEmpty()) return;

        List<Part> parts = new ArrayList<>();
        Location start = player.getLocation();
        for (Map<?, ?> entry : entries) {
            Part part = parse(entry);
            if (part == null) {
                plugin.getLogger().warning("Skipped an invalid entry in 'parts' for " + definition.getName() + ".");
                continue;
            }
            Material material = Compat.material(String.valueOf(entry.get("block"))).orElse(null);
            part.display = start.getWorld().spawn(start, BlockDisplay.class, display -> {
                display.setBlock(material.createBlockData());
                display.setPersistent(false);
                display.setGravity(false);
                display.setInterpolationDuration(2);
                display.setViewRange(1.0f);
            });
            if (!player.addPassenger(part.display)) {
                part.display.remove();
                plugin.getLogger().warning("Could not attach a species part to " + player.getName() + ".");
                continue;
            }
            parts.add(part);
        }
        if (!parts.isEmpty()) active.put(player.getUniqueId(), parts);
    }

    private Part parse(Map<?, ?> entry) {
        Material material = Compat.material(String.valueOf(entry.get("block"))).orElse(null);
        if (material == null || !material.isBlock()) return null;
        Part part = new Part();
        part.head = "head".equalsIgnoreCase(String.valueOf(entry.get("attach")));
        part.center = vec(entry.get("offset"), new Vector3f());
        part.size = vec(entry.get("size"), new Vector3f(0.2f, 0.2f, 0.2f));
        part.pivot = vec(entry.get("pivot"), new Vector3f(part.center.x, part.center.y - part.size.y / 2f, part.center.z));
        part.swing = num(entry.get("swing"), 0f);
        part.period = Math.max(0.2f, num(entry.get("swing-seconds"), 3f));
        part.phase = num(entry.get("phase"), 0f);
        String axis = String.valueOf(entry.get("swing-axis")).toLowerCase(Locale.ROOT);
        part.axisX = axis.equals("x") ? 1 : 0;
        part.axisY = axis.equals("y") ? 1 : 0;
        part.axisZ = (!axis.equals("x") && !axis.equals("y")) ? 1 : 0;
        return part;
    }

    private static Vector3f vec(Object value, Vector3f fallback) {
        if (value instanceof List<?> list && list.size() == 3
                && list.get(0) instanceof Number a && list.get(1) instanceof Number b && list.get(2) instanceof Number c) {
            return new Vector3f(a.floatValue(), b.floatValue(), c.floatValue());
        }
        return fallback;
    }

    private static float num(Object value, float fallback) {
        return value instanceof Number number ? number.floatValue() : fallback;
    }

    /** Called every tick. */
    public void tick() {
        if (active.isEmpty()) return;
        double seconds = (System.currentTimeMillis() % 1_000_000L) / 1000.0;
        float ride = (float) plugin.getConfig().getDouble("ride-height", 1.8);
        for (UUID uuid : new ArrayList<>(active.keySet())) {
            Player player = Bukkit.getPlayer(uuid);
            if (player == null || !player.isOnline() || player.isDead() || cinematics.active(player)
                    || player.hasPotionEffect(PotionEffectType.INVISIBILITY)) {
                removeParts(uuid);
                continue;
            }
            List<Part> parts = active.get(uuid);
            if (parts == null) continue;
            boolean broken = false;
            for (Part part : parts) {
                if (part.display == null || !part.display.isValid() || part.display.getVehicle() == null) { broken = true; break; }
            }
            if (broken) {
                refresh(player);
                continue;
            }
            float headYaw = player.getLocation().getYaw();
            float body = bodyYaw(player);
            for (Part part : parts) {
                part.display.setRotation(part.head ? headYaw : body, 0f);
                if (part.swing == 0f && part.applied) continue;
                float angle = part.swing == 0f ? 0f
                        : (float) Math.toRadians(part.swing * Math.sin(seconds / part.period * Math.PI * 2 + part.phase));
                Quaternionf rotation = new Quaternionf().rotationAxis(angle, part.axisX, part.axisY, part.axisZ);
                float shift = (part.head ? NECK : 0f) - ride;
                Vector3f center = new Vector3f(part.center.x, part.center.y + shift, part.center.z);
                Vector3f pivot = new Vector3f(part.pivot.x, part.pivot.y + shift, part.pivot.z);
                Vector3f corner = new Vector3f(center).sub(part.size.x / 2f, part.size.y / 2f, part.size.z / 2f);
                Vector3f translation = new Vector3f(corner).sub(pivot).rotate(rotation).add(pivot);
                part.display.setTransformation(new Transformation(translation, rotation, new Vector3f(part.size), new Quaternionf()));
                part.display.setInterpolationDelay(0);
                part.applied = true;
            }
        }
    }

    public void shutdown() {
        for (UUID uuid : new ArrayList<>(active.keySet())) removeParts(uuid);
        active.clear();
    }
}
