package com.kodari.species;

import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.potion.PotionEffectType;

import java.util.Locale;
import java.util.Optional;

/** Small helpers that look up Bukkit constants by name, without any extra libraries. */
public final class Compat {
    private Compat() {}

    private static Object field(Class<?> type, String name) {
        if (name == null) return null;
        try {
            return type.getField(name.trim().toUpperCase(Locale.ROOT)).get(null);
        } catch (ReflectiveOperationException | RuntimeException ex) {
            return null;
        }
    }

    public static Optional<Material> material(String name) {
        if (name == null || name.isBlank()) return Optional.empty();
        return Optional.ofNullable(Material.matchMaterial(name.trim()));
    }

    public static Optional<Sound> sound(String name) {
        return field(Sound.class, name) instanceof Sound sound ? Optional.of(sound) : Optional.empty();
    }

    public static Optional<PotionEffectType> potion(String name) {
        return field(PotionEffectType.class, name) instanceof PotionEffectType type ? Optional.of(type) : Optional.empty();
    }

    public static Optional<Particle> particle(String name) {
        if (name == null || name.isBlank()) return Optional.empty();
        try {
            return Optional.of(Particle.valueOf(name.trim().toUpperCase(Locale.ROOT)));
        } catch (IllegalArgumentException ex) {
            return Optional.empty();
        }
    }
}
