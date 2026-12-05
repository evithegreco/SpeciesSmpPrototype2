package com.kodari.species;

import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.player.PlayerToggleSneakEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class Cinematics implements Listener {
    private final SpeciesPlugin plugin;
    private final Storage storage;
    private final Map<UUID, Session> sessions = new HashMap<>();

    private static final class Session {
        private final Player player;
        private final String species;
        private final boolean preview;
        private final Location scene;
        private final ItemDisplay star;
        private final TextDisplay text;
        private final Interaction button;
        private final ArmorStand camera;
        private final List<Entity> backdrop;
        private final List<String> lines;
        private final int revealAt;
        private final Color color;
        private final Sound music;
        private BukkitTask task;
        private boolean started;
        private boolean internalTeleport;
        private int ticks;
        private int line = -1;

        private Session(Player player, String species, boolean preview, Location scene, ItemDisplay star,
                        TextDisplay text, Interaction button, ArmorStand camera, List<Entity> backdrop,
                        List<String> lines, int revealAt, Color color, Sound music) {
            this.player = player;
            this.species = species;
            this.preview = preview;
            this.scene = scene;
            this.star = star;
            this.text = text;
            this.button = button;
            this.camera = camera;
            this.backdrop = backdrop;
            this.lines = lines;
            this.revealAt = revealAt;
            this.color = color;
            this.music = music;
        }
    }

    public Cinematics(SpeciesPlugin plugin, Storage storage) {
        this.plugin = plugin;
        this.storage = storage;
    }

    public boolean active(Player player) {
        return sessions.containsKey(player.getUniqueId());
    }

    public boolean start(Player player, String species, boolean preview) {
        if (active(player)) return false;
        ConfigurationSection def = plugin.species(species);
        if (def == null) return false;
        ItemStack starItem = Compat.material("NETHER_STAR").map(ItemStack::new).orElse(null);
        if (starItem == null) {
            player.sendMessage("The introduction could not start: the star item is unavailable.");
            return false;
        }
        storage.saveSession(player);
        World world = player.getWorld();
        Location spawn = world.getSpawnLocation();
        int y = Math.min(world.getMaxHeight() - 12, Math.max(world.getHighestBlockYAt(spawn) + 16, plugin.getConfig().getInt("cinematic.scene-height", 80)));
        Location scene = new Location(world, spawn.getBlockX() + 0.5, y, spawn.getBlockZ() + 0.5, 0, 0);
        List<Entity> backdrop = createBackdrop(scene);
        ItemDisplay star = world.spawn(scene.clone().add(0, 1.6, 4), ItemDisplay.class, display -> {
            display.setItemStack(starItem);
            display.setPersistent(false);
            display.setGlowing(true);
            display.setBrightness(new Display.Brightness(15, 15));
        });
        TextDisplay text = world.spawn(scene.clone().add(0, 3.1, 4.2), TextDisplay.class, display -> {
            display.setBillboard(Display.Billboard.CENTER);
            display.setPersistent(false);
            display.setBrightness(new Display.Brightness(15, 15));
            display.setText(SpeciesPlugin.color(plugin.getConfig().getString("cinematic.title", "&fSPECIES SMP") + "\n\n" + plugin.getConfig().getString("cinematic.begin", "&fRight-click the star to BEGIN JOURNEY")));
        });
        Interaction button = world.spawn(scene.clone().add(0, 1.1, 4), Interaction.class, entity -> {
            entity.setInteractionWidth(1.7f);
            entity.setInteractionHeight(1.7f);
            entity.setResponsive(true);
            entity.setPersistent(false);
        });
        ArmorStand camera = world.spawn(scene, ArmorStand.class, entity -> {
            entity.setVisible(false);
            entity.setGravity(false);
            entity.setInvulnerable(true);
            entity.setSilent(true);
            entity.setPersistent(false);
        });
        List<String> lines = new ArrayList<>(plugin.getConfig().getStringList("cinematic.welcome"));
        lines.addAll(plugin.getConfig().getStringList("cinematic.pre-reveal"));
        int reveal = lines.size();
        lines.add(def.getString("name", species).toUpperCase(java.util.Locale.ROOT));
        lines.add("Your species has been revealed.");
        lines.add(def.getString("description", ""));
        lines.addAll(plugin.getConfig().getStringList("cinematic.introduction"));
        lines.addAll(Abilities.describe(def));
        Sound music = Compat.sound(plugin.getConfig().getString("cinematic.music", "MUSIC_DISC_OTHERSIDE"))
                .orElse(null);
        Session session = new Session(player, species, preview, scene, star, text, button, camera, backdrop, lines, reveal, color(def.getString("color", "WHITE")), music);
        sessions.put(player.getUniqueId(), session);
        plugin.removeAppearance(player);
        for (Session otherSession : sessions.values()) {
            if (otherSession != session) hideEntities(player, otherSession);
        }
        for (Player other : Bukkit.getOnlinePlayers()) {
            if (other.equals(player)) continue;
            player.hidePlayer(plugin, other);
            other.hidePlayer(plugin, player);
            hideEntities(other, session);
        }
        player.closeInventory();
        player.setAllowFlight(true);
        player.setFlying(true);
        player.setGravity(false);
        player.setFallDistance(0);
        session.internalTeleport = true;
        boolean teleported;
        try { teleported = player.teleport(scene); }
        finally { session.internalTeleport = false; }
        if (!teleported) {
            finish(session, false);
            player.sendMessage("The introduction could not move you to its scene.");
            return false;
        }
        if (music != null) player.playSound(player.getLocation(), music, SoundCategory.MUSIC,
                (float) plugin.getConfig().getDouble("cinematic.music-volume", 0.55), 1f);
        session.task = Bukkit.getScheduler().runTaskTimer(plugin, () -> update(session), 1L, 1L);
        return true;
    }

    private List<Entity> createBackdrop(Location scene) {
        List<Entity> backdrop = new ArrayList<>();
        Compat.material("BLACK_CONCRETE").ifPresent(material -> {
            addWall(backdrop, scene.clone().add(-8, -5, -6), material, 16, 14, 0.1f);
            addWall(backdrop, scene.clone().add(-8, -5, 10), material, 16, 14, 0.1f);
            addWall(backdrop, scene.clone().add(-8, -5, -6), material, 0.1f, 14, 16);
            addWall(backdrop, scene.clone().add(8, -5, -6), material, 0.1f, 14, 16);
            addWall(backdrop, scene.clone().add(-8, -5, -6), material, 16, 0.1f, 16);
            addWall(backdrop, scene.clone().add(-8, 9, -6), material, 16, 0.1f, 16);
        });
        return backdrop;
    }

    private void addWall(List<Entity> backdrop, Location location, org.bukkit.Material material, float x, float y, float z) {
        backdrop.add(location.getWorld().spawn(location, BlockDisplay.class, display -> {
            display.setBlock(material.createBlockData());
            display.setPersistent(false);
            display.setBrightness(new Display.Brightness(0, 0));
            display.setTransformation(new Transformation(new Vector3f(), new AxisAngle4f(),
                    new Vector3f(x, y, z), new AxisAngle4f()));
            display.setViewRange(4f);
        }));
    }

    private void update(Session session) {
        if (!session.player.isOnline()) { finish(session, false); return; }
        session.ticks++;
        Location position = session.star.getLocation();
        position.setY(session.scene.getY() + 1.6 + Math.sin(session.ticks * 0.06) * 0.15);
        position.setYaw((session.ticks * 3) % 360);
        session.star.teleport(position);
        if (session.ticks % 8 == 0) {
            if (session.line >= session.revealAt) {
                Compat.particle("DUST").ifPresent(p -> session.player.spawnParticle(p, position, 8, 0.35, 0.35, 0.35, 0, new Particle.DustOptions(session.color, 1.2f)));
            } else {
                Compat.particle("END_ROD").ifPresent(p -> session.player.spawnParticle(p, position, 3, 0.2, 0.2, 0.2, 0));
            }
        }
        if (!session.started) return;
        double travel = Math.min(1.0, session.ticks / 800.0);
        Location camera = session.scene.clone().add(Math.sin(session.ticks * 0.004) * 0.35, 0, travel * 0.8);
        Location target = session.star.getLocation();
        camera.setDirection(target.toVector().subtract(camera.clone().add(0, 1.62, 0).toVector()));
        session.camera.teleport(camera);
        if (session.player.getGameMode() == GameMode.SPECTATOR && session.player.getSpectatorTarget() != session.camera) {
            session.internalTeleport = true;
            try { session.player.setSpectatorTarget(session.camera); }
            finally { session.internalTeleport = false; }
        }
        int interval = Math.max(1, plugin.getConfig().getInt("cinematic.line-seconds", 4)) * 20;
        if ((session.ticks - 1) % interval != 0) return;
        session.line++;
        if (session.line >= session.lines.size()) {
            finish(session, true);
            return;
        }
        String line = session.lines.get(session.line);
        session.text.setText(SpeciesPlugin.color("&f" + line));
        Compat.sound(plugin.getConfig().getString("cinematic.subtitle-sound", "BLOCK_NOTE_BLOCK_CHIME"))
                .ifPresent(sound -> session.player.playSound(session.player.getLocation(), sound,
                        SoundCategory.MASTER, (float) plugin.getConfig().getDouble("cinematic.subtitle-volume", 0.7),
                        (float) plugin.getConfig().getDouble("cinematic.subtitle-pitch", 1.3)));
        if (session.line == session.revealAt) {
            session.player.sendTitle(SpeciesPlugin.color("&f" + line), SpeciesPlugin.color("&7Your species has been revealed."), 10, interval - 10, 10);
            Compat.particle("DUST").ifPresent(p -> session.player.spawnParticle(p, position, 50, 0.8, 0.8, 0.8, 0, new Particle.DustOptions(session.color, 1.5f)));
        } else {
            session.player.sendMessage(SpeciesPlugin.color("&7" + line));
        }
    }

    private Color color(String name) {
        return switch (name.toUpperCase(java.util.Locale.ROOT)) {
            case "AQUA", "BLUE" -> Color.fromRGB(120, 210, 255);
            case "GREEN", "DARK_GREEN" -> Color.fromRGB(45, 205, 100);
            case "LIGHT_PURPLE", "DARK_PURPLE" -> Color.fromRGB(170, 65, 240);
            case "GOLD", "YELLOW" -> Color.fromRGB(255, 175, 40);
            default -> Color.fromRGB(255, 255, 255);
        };
    }

    private void hideEntities(Player viewer, Session session) {
        viewer.hideEntity(plugin, session.star);
        viewer.hideEntity(plugin, session.text);
        viewer.hideEntity(plugin, session.button);
        viewer.hideEntity(plugin, session.camera);
        for (Entity entity : session.backdrop) viewer.hideEntity(plugin, entity);
    }

    public void hideSessionsFrom(Player viewer) {
        for (Session session : sessions.values()) {
            if (viewer.equals(session.player)) continue;
            hideEntities(viewer, session);
            viewer.hidePlayer(plugin, session.player);
            session.player.hidePlayer(plugin, viewer);
        }
    }

    public void recover(Player player) {
        ConfigurationSection record = storage.session(player.getUniqueId());
        if (record == null) return;
        restore(player, record, false);
        storage.clearSession(player.getUniqueId());
    }

    private void restore(Player player, ConfigurationSection record, boolean toSpawn) {
        World world = null;
        try { world = Bukkit.getWorld(UUID.fromString(record.getString("world", ""))); }
        catch (IllegalArgumentException ignored) { }
        if (world == null) world = player.getWorld();
        Location target = toSpawn ? world.getSpawnLocation() : new Location(world, record.getDouble("x"), record.getDouble("y"), record.getDouble("z"), (float) record.getDouble("yaw"), (float) record.getDouble("pitch"));
        if (player.getGameMode() == GameMode.SPECTATOR) player.setSpectatorTarget(null);
        if (record.contains("game-mode")) {
            try { player.setGameMode(GameMode.valueOf(record.getString("game-mode"))); }
            catch (IllegalArgumentException ignored) { }
        }
        player.teleport(target);
        player.setGravity(record.getBoolean("gravity", true));
        boolean allowFlight = record.getBoolean("allow-flight", false);
        player.setAllowFlight(allowFlight);
        if (allowFlight) player.setFlying(record.getBoolean("flying", false));
        if (player.getGameMode() == GameMode.SPECTATOR && record.contains("spectator-target")) {
            try {
                Entity targetEntity = Bukkit.getEntity(UUID.fromString(record.getString("spectator-target")));
                if (targetEntity != null && targetEntity.getWorld().equals(player.getWorld())) player.setSpectatorTarget(targetEntity);
            } catch (IllegalArgumentException ignored) { }
        }
        player.setFallDistance(0);
    }

    private void finish(Session session, boolean completed) {
        if (sessions.remove(session.player.getUniqueId()) == null) return;
        if (session.task != null) session.task.cancel();
        if (session.music != null) session.player.stopSound(session.music, SoundCategory.MUSIC);
        if (session.player.getGameMode() == GameMode.SPECTATOR) session.player.setSpectatorTarget(null);
        session.star.remove();
        session.text.remove();
        session.button.remove();
        session.camera.remove();
        for (Entity entity : session.backdrop) entity.remove();
        ConfigurationSection record = storage.session(session.player.getUniqueId());
        if (record != null) restore(session.player, record, completed && !session.preview);
        for (Player other : Bukkit.getOnlinePlayers()) {
            if (other.equals(session.player) || active(other)) continue;
            session.player.showPlayer(plugin, other);
            other.showPlayer(plugin, session.player);
        }
        if (completed && !session.preview) storage.completeAndClear(session.player.getUniqueId());
        else storage.clearSession(session.player.getUniqueId());
        plugin.refreshAppearance(session.player);
        if (completed && session.player.isOnline()) session.player.sendTitle("", SpeciesPlugin.color("&fYour journey begins now."), 10, 60, 10);
    }

    public void disconnect(Player player) {
        Session session = sessions.get(player.getUniqueId());
        if (session != null) finish(session, false);
    }

    public void shutdown() {
        for (Session session : new ArrayList<>(sessions.values())) finish(session, false);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onInteractEntity(PlayerInteractEntityEvent event) {
        Session session = sessions.get(event.getPlayer().getUniqueId());
        if (session != null) {
            event.setCancelled(true);
            if (!session.started && event.getRightClicked().getUniqueId().equals(session.button.getUniqueId())) {
                session.started = true;
                session.ticks = 0;
                session.button.remove();
                session.text.setText("");
                session.player.setGameMode(GameMode.SPECTATOR);
                if (session.player.getGameMode() != GameMode.SPECTATOR) {
                    finish(session, false);
                    session.player.sendMessage("The cinematic camera could not start because spectator mode was blocked.");
                    return;
                }
                session.internalTeleport = true;
                try { session.player.setSpectatorTarget(session.camera); }
                finally { session.internalTeleport = false; }
            }
        } else if (event.getRightClicked() instanceof Player target && active(target)) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onMove(PlayerMoveEvent event) {
        if (event instanceof PlayerTeleportEvent || !active(event.getPlayer())) return;
        event.setTo(event.getFrom());
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        Session session = sessions.get(event.getPlayer().getUniqueId());
        if (session != null && !session.internalTeleport) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onSneak(PlayerToggleSneakEvent event) {
        if (active(event.getPlayer())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDamage(EntityDamageEvent event) {
        if (event.getEntity() instanceof Player player && active(player)) event.setCancelled(true);
        if (event instanceof EntityDamageByEntityEvent attack) {
            Entity source = attack.getDamager();
            if (source instanceof Player player && active(player)) event.setCancelled(true);
            if (source instanceof Projectile projectile && projectile.getShooter() instanceof Player player && active(player)) event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onInteract(PlayerInteractEvent event) { if (active(event.getPlayer())) event.setCancelled(true); }
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onBreak(BlockBreakEvent event) { if (active(event.getPlayer())) event.setCancelled(true); }
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPlace(BlockPlaceEvent event) { if (active(event.getPlayer())) event.setCancelled(true); }
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDrop(PlayerDropItemEvent event) { if (active(event.getPlayer())) event.setCancelled(true); }
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPickup(EntityPickupItemEvent event) { if (event.getEntity() instanceof Player player && active(player)) event.setCancelled(true); }
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onSwap(PlayerSwapHandItemsEvent event) { if (active(event.getPlayer())) event.setCancelled(true); }
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onInventory(InventoryClickEvent event) { if (event.getWhoClicked() instanceof Player player && active(player)) event.setCancelled(true); }
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onOpen(InventoryOpenEvent event) { if (event.getPlayer() instanceof Player player && active(player)) event.setCancelled(true); }
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onCommand(PlayerCommandPreprocessEvent event) { if (active(event.getPlayer())) event.setCancelled(true); }
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onHunger(FoodLevelChangeEvent event) { if (event.getEntity() instanceof Player player && active(player)) event.setCancelled(true); }
}