package com.mikaeel.nickbook.service;

import com.mikaeel.nickbook.NickBookPlugin;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.logging.Level;

/**
 * Reflection-only 1.8.8 NMS GameProfile disguise (username + skin).
 * Safe on Java 17 runtime (never touches java.lang.reflect.Field#modifiers).
 * Zero compile-time NMS or authlib dependencies.
 */
public final class NickDisguise {
    private static final class SavedTexture {
        final String value;
        final String signature;

        SavedTexture(String value, String signature) {
            this.value = value;
            this.signature = signature;
        }
    }

    private final NickBookPlugin plugin;
    private final Map<UUID, String> realNames = new ConcurrentHashMap<UUID, String>();
    private final Map<UUID, List<SavedTexture>> realTextures = new ConcurrentHashMap<UUID, List<SavedTexture>>();

    private boolean initialized;
    private boolean broken;

    private Method craftPlayerGetHandle;
    private Method craftPlayerGetProfile;
    private Field profileNameField;
    private Method profileGetProperties;
    private Method propertiesGet;
    private Method propertiesRemoveAll;
    private Method propertiesPut;
    private Constructor<?> propertyCtor2;
    private Constructor<?> propertyCtor3;
    private Method propertyGetValue;
    private Method propertyGetSignature;

    private Field entityPlayerConnection;
    private Method sendPacket;

    private Constructor<?> playerInfoCtor;
    private Object actionRemovePlayer;
    private Object actionAddPlayer;

    private Field entityDimensionField;
    private Method entityGetWorld;
    private Method worldGetDifficulty;
    private Method worldGetWorldData;
    private Method worldDataGetType;
    private Field interactManagerField;
    private Method interactGetGameMode;
    private Constructor<?> respawnPacketCtor;

    private Method craftServerGetHandle;
    private Field playersByNameField;
    private Method playerListGetPlayer;

    public NickDisguise(NickBookPlugin plugin) {
        this.plugin = plugin;
    }

    public void snapshotRealIdentity(Player player) {
        if (player == null) {
            return;
        }
        UUID uuid = player.getUniqueId();
        realNames.putIfAbsent(uuid, player.getName());
        if (realTextures.containsKey(uuid)) {
            return;
        }
        if (!ensureInit(player)) {
            return;
        }
        try {
            Object profile = craftPlayerGetProfile.invoke(player);
            Object props = profileGetProperties.invoke(profile);
            Collection<?> textures = (Collection<?>) propertiesGet.invoke(props, "textures");
            List<SavedTexture> copy = new ArrayList<SavedTexture>();
            if (textures != null) {
                for (Object prop : textures) {
                    String val = (String) propertyGetValue.invoke(prop);
                    String sig = (String) propertyGetSignature.invoke(prop);
                    if (val != null) {
                        copy.add(new SavedTexture(val, sig));
                    }
                }
            }
            realTextures.put(uuid, copy);
        } catch (Throwable t) {
            plugin.getLogger().log(Level.WARNING, "[NickBook] Could not snapshot skin textures for " + player.getName(), t);
        }
    }

    public String getRealName(Player player) {
        if (player == null) {
            return "";
        }
        String stored = realNames.get(player.getUniqueId());
        return stored != null ? stored : player.getName();
    }

    public void clearCache(UUID uuid) {
        realNames.remove(uuid);
        realTextures.remove(uuid);
    }

    public String sanitizeNick(String raw) {
        if (raw == null) {
            return "Player";
        }
        String clean = raw.replaceAll("[^A-Za-z0-9_]", "");
        if (clean.isEmpty()) {
            clean = "Player";
        }
        return clean.length() > 16 ? clean.substring(0, 16) : clean;
    }

    public boolean apply(Player player, String nickRaw, String skinMode, Runnable afterRefresh) {
        if (player == null || !player.isOnline()) {
            return false;
        }
        snapshotRealIdentity(player);
        if (!plugin.getConfig().getBoolean("disguise-profile", true)) {
            if (afterRefresh != null) {
                afterRefresh.run();
            }
            return false;
        }
        if (!ensureInit(player)) {
            if (afterRefresh != null) {
                afterRefresh.run();
            }
            return false;
        }

        String targetName = sanitizeNick(nickRaw);
        return swapProfile(player, targetName, skinMode, true, afterRefresh);
    }

    public boolean reset(Player player, boolean asyncViewerRefresh, Runnable afterRefresh) {
        if (player == null) {
            return false;
        }
        String realName = getRealName(player);
        if (!plugin.getConfig().getBoolean("disguise-profile", true) || !ensureInit(player)) {
            if (afterRefresh != null) {
                afterRefresh.run();
            }
            return false;
        }
        return swapProfile(player, realName, "normal", asyncViewerRefresh, afterRefresh);
    }

    private boolean swapProfile(Player player, String targetName, String skinMode, boolean refreshViewers, Runnable afterRefresh) {
        try {
            Object handle = craftPlayerGetHandle.invoke(player);
            Object profile = craftPlayerGetProfile.invoke(player);

            // Capture viewers who can currently see this player so vanished players stay hidden.
            List<Player> viewers = new ArrayList<Player>();
            if (refreshViewers && player.isOnline()) {
                for (Player other : Bukkit.getOnlinePlayers()) {
                    if (!other.getUniqueId().equals(player.getUniqueId()) && other.canSee(player)) {
                        viewers.add(other);
                    }
                }
                for (Player viewer : viewers) {
                    viewer.hidePlayer(player);
                }
            }

            // Remove self from own tab cache before mutating profile.
            if (refreshViewers && player.isOnline()) {
                sendPlayerInfo(player, handle, actionRemovePlayer);
            }

            // Mutate GameProfile.name and re-index PlayerList.playersByName so vanilla commands find the player.
            profileNameField.set(profile, targetName);
            updatePlayersByName(handle, targetName);

            // Apply skin preference to GameProfile properties.
            boolean skinChanged = applySkinProperties(player.getUniqueId(), profile, skinMode);

            if (!refreshViewers || !player.isOnline()) {
                if (afterRefresh != null) {
                    afterRefresh.run();
                }
                return true;
            }

            // Add self back with updated profile.
            sendPlayerInfo(player, handle, actionAddPlayer);

            // Optional self-respawn packet so the player also sees their own skin swap.
            if (skinChanged && plugin.getConfig().getBoolean("self-respawn-refresh", true)) {
                refreshSelfSkin(player, handle);
            }

            // 2-tick delay guarantees 1.8.8/1.8.9 clients finish REMOVE_PLAYER + EntityDestroy
            // before receiving ADD_PLAYER + NamedEntitySpawn with the new username and skin.
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (!player.isOnline()) {
                    return;
                }
                for (Player viewer : viewers) {
                    if (viewer.isOnline()) {
                        viewer.showPlayer(player);
                    }
                }
                if (afterRefresh != null) {
                    afterRefresh.run();
                }
            }, 2L);
            return true;
        } catch (Throwable ex) {
            plugin.getLogger().log(Level.WARNING, "[NickBook] Failed to update GameProfile disguise for " + player.getName(), ex);
            if (afterRefresh != null) {
                afterRefresh.run();
            }
            return false;
        }
    }

    private boolean applySkinProperties(UUID uuid, Object profile, String skinMode) throws Exception {
        String mode = skinMode == null ? "normal" : skinMode.toLowerCase(Locale.ROOT);
        Object props = profileGetProperties.invoke(profile);

        if ("normal".equals(mode)) {
            propertiesRemoveAll.invoke(props, "textures");
            List<SavedTexture> saved = realTextures.get(uuid);
            if (saved != null) {
                for (SavedTexture tex : saved) {
                    Object prop = (tex.signature != null && !tex.signature.isEmpty())
                            ? propertyCtor3.newInstance("textures", tex.value, tex.signature)
                            : propertyCtor2.newInstance("textures", tex.value);
                    propertiesPut.invoke(props, "textures", prop);
                }
            }
            return true;
        }

        if ("random".equals(mode)) {
            List<Map<?, ?>> customSkins = plugin.getConfig().getMapList("random-skins");
            if (customSkins != null && !customSkins.isEmpty()) {
                Map<?, ?> chosen = customSkins.get(ThreadLocalRandom.current().nextInt(customSkins.size()));
                Object valObj = chosen.get("value");
                Object sigObj = chosen.get("signature");
                if (valObj != null) {
                    propertiesRemoveAll.invoke(props, "textures");
                    String val = String.valueOf(valObj);
                    String sig = sigObj == null ? "" : String.valueOf(sigObj);
                    Object prop = !sig.isEmpty()
                            ? propertyCtor3.newInstance("textures", val, sig)
                            : propertyCtor2.newInstance("textures", val);
                    propertiesPut.invoke(props, "textures", prop);
                    return true;
                }
            }
            // Fallback: strip real skin textures so real skin is hidden (renders Steve/Alex).
            propertiesRemoveAll.invoke(props, "textures");
            return true;
        }

        // "alex" or "steve": strip textures so 1.8.8 client renders default Steve/Alex skin.
        propertiesRemoveAll.invoke(props, "textures");
        return true;
    }

    @SuppressWarnings("unchecked")
    private void updatePlayersByName(Object entityPlayer, String newName) {
        if (craftServerGetHandle == null || playersByNameField == null || newName == null) {
            return;
        }
        try {
            Object playerList = craftServerGetHandle.invoke(Bukkit.getServer());
            Object mapObj = playersByNameField.get(playerList);
            if (!(mapObj instanceof Map)) {
                return;
            }
            Map<Object, Object> map = (Map<Object, Object>) mapObj;

            // Remove every old key pointing to this exact EntityPlayer so no stale name lingers.
            Iterator<Map.Entry<Object, Object>> it = map.entrySet().iterator();
            while (it.hasNext()) {
                Map.Entry<Object, Object> entry = it.next();
                if (entry.getValue() == entityPlayer) {
                    it.remove();
                }
            }

            // Spigot/Paper/PandaSpigot/CarbonSpigot 1.8.8 index playersByName by lowercase key
            // (or via CaseInsensitiveMap). Putting lowercase first works on both!
            String lower = newName.toLowerCase(Locale.ROOT);
            boolean caseInsensitive = map.getClass().getName().toLowerCase(Locale.ROOT).contains("caseinsensitive");
            if (caseInsensitive) {
                map.put(newName, entityPlayer);
            } else {
                map.put(lower, entityPlayer);
            }

            // Verify against live PlayerList.getPlayer(String); if fork expects exact case, add exact key too.
            if (playerListGetPlayer != null) {
                Object foundMixed = playerListGetPlayer.invoke(playerList, newName);
                if (foundMixed != entityPlayer) {
                    map.put(newName, entityPlayer);
                }
                Object foundLower = playerListGetPlayer.invoke(playerList, lower);
                if (foundLower != entityPlayer) {
                    map.put(lower, entityPlayer);
                }
            }
        } catch (Throwable ex) {
            plugin.getLogger().log(Level.WARNING, "[NickBook] Could not re-index playersByName for " + newName, ex);
        }
    }

    private void sendPlayerInfo(Player target, Object entityPlayer, Object action) throws Exception {
        Object packet = playerInfoCtor.newInstance(action, Collections.singletonList(entityPlayer));
        Object targetHandle = craftPlayerGetHandle.invoke(target);
        Object connection = entityPlayerConnection.get(targetHandle);
        sendPacket.invoke(connection, packet);
    }

    private void refreshSelfSkin(Player player, Object handle) {
        if (respawnPacketCtor == null) {
            return;
        }
        try {
            Location loc = player.getLocation().clone();
            boolean allowFlight = player.getAllowFlight();
            boolean flying = player.isFlying();
            float walkSpeed = player.getWalkSpeed();
            float flySpeed = player.getFlySpeed();
            float exp = player.getExp();
            int level = player.getLevel();
            double health = player.getHealth();
            int food = player.getFoodLevel();
            int heldSlot = player.getInventory().getHeldItemSlot();

            int dimension = entityDimensionField.getInt(handle);
            Object world = entityGetWorld.invoke(handle);
            Object difficulty = worldGetDifficulty.invoke(world);
            Object worldData = worldGetWorldData.invoke(world);
            Object worldType = worldDataGetType.invoke(worldData);
            Object interact = interactManagerField.get(handle);
            Object gameMode = interactGetGameMode.invoke(interact);

            Object respawn = respawnPacketCtor.newInstance(dimension, difficulty, worldType, gameMode);
            Object connection = entityPlayerConnection.get(handle);
            sendPacket.invoke(connection, respawn);

            player.teleport(loc);
            player.setAllowFlight(allowFlight);
            if (allowFlight) {
                player.setFlying(flying);
            }
            player.setWalkSpeed(walkSpeed);
            player.setFlySpeed(flySpeed);
            player.setLevel(level);
            player.setExp(exp);
            player.setHealth(Math.min(health, player.getMaxHealth()));
            player.setFoodLevel(food);
            player.getInventory().setHeldItemSlot(heldSlot);
            player.updateInventory();
        } catch (Throwable ignored) {
            // Self respawn refresh is optional; other players still see the disguise.
        }
    }

    private synchronized boolean ensureInit(Player sample) {
        if (initialized) {
            return !broken;
        }
        try {
            String version = sample.getServer().getClass().getPackage().getName().split("\\.")[3];
            String nms = "net.minecraft.server." + version + ".";
            String obc = "org.bukkit.craftbukkit." + version + ".";

            Class<?> craftPlayerClass = Class.forName(obc + "entity.CraftPlayer");
            Class<?> craftServerClass = Class.forName(obc + "CraftServer");
            Class<?> entityPlayerClass = Class.forName(nms + "EntityPlayer");
            Class<?> entityClass = Class.forName(nms + "Entity");
            Class<?> playerConnectionClass = Class.forName(nms + "PlayerConnection");
            Class<?> packetClass = Class.forName(nms + "Packet");
            Class<?> playerInfoClass = Class.forName(nms + "PacketPlayOutPlayerInfo");
            Class<?> playerInfoActionClass = Class.forName(nms + "PacketPlayOutPlayerInfo$EnumPlayerInfoAction");
            Class<?> gameProfileClass = Class.forName("com.mojang.authlib.GameProfile");
            Class<?> propertyClass = Class.forName("com.mojang.authlib.properties.Property");

            craftPlayerGetHandle = craftPlayerClass.getMethod("getHandle");
            craftPlayerGetProfile = craftPlayerClass.getMethod("getProfile");

            profileNameField = gameProfileClass.getDeclaredField("name");
            profileNameField.setAccessible(true);
            profileGetProperties = gameProfileClass.getMethod("getProperties");

            Object sampleProfile = craftPlayerGetProfile.invoke(sample);
            Object sampleProps = profileGetProperties.invoke(sampleProfile);
            Class<?> propsClass = sampleProps.getClass();
            propertiesGet = findMethod(propsClass, "get", Object.class);
            propertiesRemoveAll = findMethod(propsClass, "removeAll", Object.class);
            propertiesPut = findMethod(propsClass, "put", Object.class, Object.class);

            propertyCtor2 = propertyClass.getConstructor(String.class, String.class);
            propertyCtor3 = propertyClass.getConstructor(String.class, String.class, String.class);
            propertyGetValue = propertyClass.getMethod("getValue");
            propertyGetSignature = propertyClass.getMethod("getSignature");

            entityPlayerConnection = entityPlayerClass.getField("playerConnection");
            sendPacket = playerConnectionClass.getMethod("sendPacket", packetClass);

            playerInfoCtor = playerInfoClass.getConstructor(playerInfoActionClass, Iterable.class);
            actionRemovePlayer = findEnumConstant(playerInfoActionClass, "REMOVE_PLAYER");
            actionAddPlayer = findEnumConstant(playerInfoActionClass, "ADD_PLAYER");

            // PlayerList.playersByName and PlayerList.getPlayer(String) lookup.
            try {
                craftServerGetHandle = craftServerClass.getMethod("getHandle");
                Object pl = craftServerGetHandle.invoke(Bukkit.getServer());
                playersByNameField = findField(pl.getClass(), "playersByName");
                if (playersByNameField != null) {
                    playersByNameField.setAccessible(true);
                }
                playerListGetPlayer = findMethod(pl.getClass(), "getPlayer", String.class);
            } catch (Throwable ignored) {
                craftServerGetHandle = null;
                playersByNameField = null;
                playerListGetPlayer = null;
            }

            // Optional self-respawn packet reflection.
            try {
                Class<?> worldClass = Class.forName(nms + "World");
                Class<?> worldDataClass = Class.forName(nms + "WorldData");
                Class<?> enumDifficultyClass = Class.forName(nms + "EnumDifficulty");
                Class<?> worldTypeClass = Class.forName(nms + "WorldType");
                Class<?> enumGamemodeClass = Class.forName(nms + "WorldSettings$EnumGamemode");
                Class<?> interactClass = Class.forName(nms + "PlayerInteractManager");
                Class<?> respawnClass = Class.forName(nms + "PacketPlayOutRespawn");

                entityDimensionField = findField(entityClass, "dimension");
                if (entityDimensionField != null) {
                    entityDimensionField.setAccessible(true);
                }
                entityGetWorld = entityClass.getMethod("getWorld");
                worldGetDifficulty = worldClass.getMethod("getDifficulty");
                worldGetWorldData = worldClass.getMethod("getWorldData");
                worldDataGetType = worldDataClass.getMethod("getType");
                interactManagerField = entityPlayerClass.getField("playerInteractManager");
                interactGetGameMode = interactClass.getMethod("getGameMode");
                respawnPacketCtor = respawnClass.getConstructor(int.class, enumDifficultyClass, worldTypeClass, enumGamemodeClass);
            } catch (Throwable ignored) {
                respawnPacketCtor = null;
            }

            initialized = true;
            return true;
        } catch (Throwable ex) {
            broken = true;
            initialized = true;
            plugin.getLogger().log(Level.WARNING, "[NickBook] NMS GameProfile disguise unavailable on this server.", ex);
            return false;
        }
    }

    private static Object findEnumConstant(Class<?> enumClass, String name) {
        Object[] constants = enumClass.getEnumConstants();
        if (constants != null) {
            for (Object constant : constants) {
                if (((Enum<?>) constant).name().equals(name)) {
                    return constant;
                }
            }
        }
        throw new IllegalStateException("Missing enum constant " + name + " in " + enumClass.getName());
    }

    private static Field findField(Class<?> clazz, String name) {
        Class<?> cur = clazz;
        while (cur != null) {
            try {
                return cur.getDeclaredField(name);
            } catch (NoSuchFieldException ignored) {
                cur = cur.getSuperclass();
            }
        }
        return null;
    }

    private static Method findMethod(Class<?> clazz, String name, Class<?>... params) throws NoSuchMethodException {
        try {
            Method m = clazz.getMethod(name, params);
            m.setAccessible(true);
            return m;
        } catch (NoSuchMethodException ignored) {
            for (Method m : clazz.getMethods()) {
                if (m.getName().equals(name) && m.getParameterTypes().length == params.length) {
                    m.setAccessible(true);
                    return m;
                }
            }
            throw new NoSuchMethodException(clazz.getName() + "." + name);
        }
    }
}
