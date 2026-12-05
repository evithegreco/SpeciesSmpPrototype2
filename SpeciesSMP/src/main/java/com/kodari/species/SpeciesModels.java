/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  org.bukkit.Bukkit
 *  org.bukkit.Location
 *  org.bukkit.Material
 *  org.bukkit.configuration.ConfigurationSection
 *  org.bukkit.entity.BlockDisplay
 *  org.bukkit.entity.Entity
 *  org.bukkit.entity.Player
 *  org.bukkit.potion.PotionEffectType
 *  org.bukkit.util.Transformation
 *  org.joml.Quaternionf
 *  org.joml.Quaternionfc
 *  org.joml.Vector3f
 *  org.joml.Vector3fc
 */
package com.kodari.species;

import com.kodari.species.Cinematics;
import com.kodari.species.Compat;
import com.kodari.species.SpeciesPlugin;
import com.kodari.species.Storage;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Quaternionfc;
import org.joml.Vector3f;
import org.joml.Vector3fc;

public final class SpeciesModels {
    private static final float NECK = 1.4f;
    private static final Method BODY_YAW = SpeciesModels.findBodyYaw();
    private final SpeciesPlugin plugin;
    private final Storage storage;
    private final Cinematics cinematics;
    private final Map<UUID, List<Part>> active = new HashMap<UUID, List<Part>>();

    public SpeciesModels(SpeciesPlugin plugin, Storage storage, Cinematics cinematics) {
        this.plugin = plugin;
        this.storage = storage;
        this.cinematics = cinematics;
    }

    private static Method findBodyYaw() {
        try {
            return Player.class.getMethod("getBodyYaw", new Class[0]);
        }
        catch (NoSuchMethodException ex) {
            return null;
        }
    }

    private static float bodyYaw(Player player) {
        if (BODY_YAW != null) {
            try {
                return ((Number)BODY_YAW.invoke((Object)player, new Object[0])).floatValue();
            }
            catch (ReflectiveOperationException | RuntimeException exception) {
                // empty catch block
            }
        }
        return player.getLocation().getYaw();
    }

    public void remove(Player player) {
        this.removeParts(player.getUniqueId());
    }

    private void removeParts(UUID uuid) {
        List<Part> parts = this.active.remove(uuid);
        if (parts == null) {
            return;
        }
        for (Part part : parts) {
            if (part.display == null) continue;
            part.display.remove();
        }
    }

    public void refresh(Player player) {
        this.remove(player);
        if (!player.isOnline() || player.isDead() || this.cinematics.active(player) || !this.storage.completed(player.getUniqueId())) {
            return;
        }
        ConfigurationSection definition = this.plugin.species(this.storage.speciesOf(player));
        if (definition == null) {
            return;
        }
        List<Map<?, ?>> entries = definition.getMapList("parts");
        if (entries.isEmpty()) {
            return;
        }
        ArrayList<Part> parts = new ArrayList<Part>();
        Part[] byIndex = new Part[entries.size()];
        Location start = player.getLocation();
        int index = -1;
        for (Map<?, ?> entry : entries) {
            ++index;
            Part part = this.parse(entry);
            if (part == null) {
                this.plugin.getLogger().warning("Skipped an invalid entry in 'parts' for " + definition.getName() + ".");
                continue;
            }
            Object parentValue = entry.get("parent");
            if (parentValue instanceof Number) {
                int parentIndex = ((Number)parentValue).intValue();
                if (parentIndex >= 0 && parentIndex < index && byIndex[parentIndex] != null) {
                    part.parent = byIndex[parentIndex];
                } else {
                    this.plugin.getLogger().warning("Part " + index + " of " + definition.getName() + " has an invalid 'parent' (must be an earlier part).");
                }
            }
            part.animated = part.swing != 0.0f || part.parent != null && part.parent.animated;
            byIndex[index] = part;
            boolean bright = part.bright;
            Material material = Compat.material(String.valueOf(entry.get("block"))).orElse(null);
            part.display = (BlockDisplay)start.getWorld().spawn(start, BlockDisplay.class, display -> {
                display.setBlock(material.createBlockData());
                display.setPersistent(false);
                display.setGravity(false);
                display.setInterpolationDuration(2);
                display.setViewRange(1.0f);
                if (bright) {
                    display.setBrightness(new Display.Brightness(15, 15));
                }
            });
            if (!player.addPassenger((Entity)part.display)) {
                part.display.remove();
                this.plugin.getLogger().warning("Could not attach a species part to " + player.getName() + ".");
                continue;
            }
            parts.add(part);
        }
        if (!parts.isEmpty()) {
            this.active.put(player.getUniqueId(), parts);
        }
    }

    private Part parse(Map<?, ?> entry) {
        Material material = Compat.material(String.valueOf(entry.get("block"))).orElse(null);
        if (material == null || !material.isBlock()) {
            return null;
        }
        Part part = new Part();
        part.head = "head".equalsIgnoreCase(String.valueOf(entry.get("attach")));
        part.center = SpeciesModels.vec(entry.get("offset"), new Vector3f());
        part.size = SpeciesModels.vec(entry.get("size"), new Vector3f(0.2f, 0.2f, 0.2f));
        part.pivot = SpeciesModels.vec(entry.get("pivot"), new Vector3f(part.center.x, part.center.y - part.size.y / 2.0f, part.center.z));
        part.swing = SpeciesModels.num(entry.get("swing"), 0.0f);
        part.period = Math.max(0.2f, SpeciesModels.num(entry.get("swing-seconds"), 3.0f));
        part.phase = SpeciesModels.num(entry.get("phase"), 0.0f);
        Vector3f rot = SpeciesModels.vec(entry.get("rot"), new Vector3f());
        part.staticRot = new Quaternionf().rotationYXZ((float)Math.toRadians((double)rot.y), (float)Math.toRadians((double)rot.x), (float)Math.toRadians((double)rot.z));
        part.bright = Boolean.TRUE.equals(entry.get("bright"));
        Vector3f custom = SpeciesModels.vec(entry.get("swing-axis"), null);
        if (custom != null && custom.lengthSquared() > 1.0E-6f) {
            custom.normalize();
            part.axisX = custom.x;
            part.axisY = custom.y;
            part.axisZ = custom.z;
        } else {
            String axis = String.valueOf(entry.get("swing-axis")).toLowerCase(Locale.ROOT);
            part.axisX = axis.equals("x") ? 1.0f : 0.0f;
            part.axisY = axis.equals("y") ? 1.0f : 0.0f;
            part.axisZ = !axis.equals("x") && !axis.equals("y") ? 1.0f : 0.0f;
        }
        return part;
    }

    private static Vector3f vec(Object value, Vector3f fallback) {
        Object e;
        List list;
        if (value instanceof List && (list = (List)value).size() == 3 && (e = list.get(0)) instanceof Number) {
            Number a = (Number)e;
            e = list.get(1);
            if (e instanceof Number) {
                Number b = (Number)e;
                e = list.get(2);
                if (e instanceof Number) {
                    Number c = (Number)e;
                    return new Vector3f(a.floatValue(), b.floatValue(), c.floatValue());
                }
            }
        }
        return fallback;
    }

    private static float num(Object value, float fallback) {
        float f;
        if (value instanceof Number) {
            Number number = (Number)value;
            f = number.floatValue();
        } else {
            f = fallback;
        }
        return f;
    }

    public void tick() {
        if (this.active.isEmpty()) {
            return;
        }
        double seconds = (double)(System.currentTimeMillis() % 1000000L) / 1000.0;
        float configRide = (float)this.plugin.getConfig().getDouble("ride-height", 1.8);
        for (UUID uuid : new ArrayList<UUID>(this.active.keySet())) {
            Player player = Bukkit.getPlayer((UUID)uuid);
            if (player == null || !player.isOnline() || player.isDead() || this.cinematics.active(player) || player.hasPotionEffect(PotionEffectType.INVISIBILITY)) {
                this.removeParts(uuid);
                continue;
            }
            List<Part> parts = this.active.get(uuid);
            if (parts == null) continue;
            boolean broken = false;
            for (Part part : parts) {
                if (part.display != null && part.display.isValid() && part.display.getVehicle() != null) continue;
                broken = true;
                break;
            }
            if (broken) {
                this.refresh(player);
                continue;
            }
            float headYaw = player.getLocation().getYaw();
            float headPitch = player.getLocation().getPitch();
            float body = SpeciesModels.bodyYaw(player);
            // ride point follows the hitbox height (1.8 standing, 1.5 crouching); fixed values, so no jitter while moving
            float ride = Math.max(0.5f, configRide + ((float)player.getHeight() - 1.8f));
            boolean sneaking = player.isSneaking() && !player.isGliding() && !player.isSwimming();
            float bodyDrop = sneaking ? (float)this.plugin.getConfig().getDouble("sneak.body-drop", 0.31) : 0.0f;
            float headDrop = sneaking ? (float)this.plugin.getConfig().getDouble("sneak.head-drop", 0.37) : 0.0f;
            float tilt = sneaking ? (float)Math.toRadians(this.plugin.getConfig().getDouble("sneak.body-tilt", 28.6)) : 0.0f;
            Quaternionf pitchRot = new Quaternionf().rotationX((float)Math.toRadians((double)headPitch));
            Quaternionf tiltRot = new Quaternionf().rotationX(tilt);
            for (Part part : parts) {
                part.display.setRotation(part.head ? headYaw : body, 0.0f);
                boolean pitchChanged = part.head && Math.abs(headPitch - part.lastPitch) > 0.5f;
                boolean poseChanged = sneaking != part.lastSneak || Math.abs(ride - part.lastRide) > 0.02f;
                if (!part.animated && part.applied && !pitchChanged && !poseChanged) continue;
                Quaternionf swingRot = SpeciesModels.swingRotation(part, seconds);
                float shift = (part.head ? 1.4f : 0.0f) - ride;
                Vector3f center = new Vector3f(part.center.x, part.center.y + shift, part.center.z);
                Vector3f pivot = new Vector3f(part.pivot.x, part.pivot.y + shift, part.pivot.z);
                // the cube is rotated about its own centre by 'rot', then swung about its pivot
                Vector3f half = new Vector3f(part.size).mul(0.5f).rotate((Quaternionfc)part.staticRot);
                Vector3f translation = new Vector3f((Vector3fc)center).sub((Vector3fc)half).sub((Vector3fc)pivot).rotate((Quaternionfc)swingRot).add((Vector3fc)pivot);
                Quaternionf rotation = new Quaternionf((Quaternionfc)swingRot).mul((Quaternionfc)part.staticRot);
                // follow every parent joint (nearest first), so chains such as the tail bend smoothly
                for (Part ancestor = part.parent; ancestor != null; ancestor = ancestor.parent) {
                    Quaternionf ancestorRot = SpeciesModels.swingRotation(ancestor, seconds);
                    Vector3f ancestorPivot = new Vector3f(ancestor.pivot.x, ancestor.pivot.y + shift, ancestor.pivot.z);
                    translation.sub((Vector3fc)ancestorPivot).rotate((Quaternionfc)ancestorRot).add((Vector3fc)ancestorPivot);
                    rotation = new Quaternionf((Quaternionfc)ancestorRot).mul((Quaternionfc)rotation);
                }
                if (part.head) {
                    // Tilt the ear around the neck by the player's pitch, then lower it when crouching.
                    Vector3f neck = new Vector3f(0.0f, shift, 0.0f);
                    translation.sub((Vector3fc)neck).rotate((Quaternionfc)pitchRot).add((Vector3fc)neck).sub(0.0f, headDrop, 0.0f);
                    rotation = new Quaternionf((Quaternionfc)pitchRot).mul((Quaternionfc)rotation);
                    part.lastPitch = headPitch;
                } else if (sneaking) {
                    // Lean body parts forward around the shoulders, then lower them, like the vanilla crouch pose.
                    Vector3f shoulder = new Vector3f(0.0f, 1.4f - ride, 0.0f);
                    translation.sub((Vector3fc)shoulder).rotate((Quaternionfc)tiltRot).add((Vector3fc)shoulder).sub(0.0f, bodyDrop, 0.0f);
                    rotation = new Quaternionf((Quaternionfc)tiltRot).mul((Quaternionfc)rotation);
                }
                part.lastSneak = sneaking;
                part.lastRide = ride;
                part.display.setTransformation(new Transformation(translation, rotation, new Vector3f((Vector3fc)part.size), new Quaternionf()));
                part.display.setInterpolationDelay(0);
                part.applied = true;
            }
        }
    }

    private static Quaternionf swingRotation(Part part, double seconds) {
        float angle = part.swing == 0.0f ? 0.0f : (float)Math.toRadians((double)part.swing * Math.sin(seconds / (double)part.period * Math.PI * 2.0 + (double)part.phase));
        return new Quaternionf().rotationAxis(angle, part.axisX, part.axisY, part.axisZ);
    }

    public void shutdown() {
        for (UUID uuid : new ArrayList<UUID>(this.active.keySet())) {
            this.removeParts(uuid);
        }
        this.active.clear();
    }

    private static final class Part {
        BlockDisplay display;
        boolean head;
        Vector3f center;
        Vector3f size;
        Vector3f pivot;
        float axisX;
        float axisY;
        float axisZ;
        float swing;
        float period;
        float phase;
        boolean applied;
        float lastPitch;
        float lastRide;
        boolean lastSneak;
        Quaternionf staticRot = new Quaternionf();
        Part parent;
        boolean animated;
        boolean bright;

        private Part() {
        }
    }
}

