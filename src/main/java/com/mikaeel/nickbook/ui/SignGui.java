package com.mikaeel.nickbook.ui;

import com.mikaeel.nickbook.NickBookPlugin;
import com.mikaeel.nickbook.hook.CommandTabHook;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.logging.Level;

/**
 * Reflection-only 1.8.8 virtual Sign Editor GUI (Hypixel-style custom nickname input).
 * Never modifies real world blocks: sends a client-only sign at y=0, opens the sign editor,
 * intercepts PacketPlayInUpdateSign via CommandTabHook, and restores the client block view.
 */
public final class SignGui {
    private static final String POINTER_LINE = "^^^^^^^^^^^^^^^";

    private static final class PendingSign {
        final Location location;
        final Material originalType;
        final byte originalData;
        final Consumer<String> callback;
        final long createdAt;

        PendingSign(Location location, Material originalType, byte originalData, Consumer<String> callback) {
            this.location = location;
            this.originalType = originalType;
            this.originalData = originalData;
            this.callback = callback;
            this.createdAt = System.currentTimeMillis();
        }
    }

    private static final Map<UUID, PendingSign> pending = new ConcurrentHashMap<UUID, PendingSign>();

    private static boolean initialized;
    private static boolean broken;

    private static Method craftPlayerGetHandle;
    private static Field playerConnectionField;
    private static Method sendPacket;
    private static Constructor<?> blockPositionCtor;
    private static Constructor<?> openSignEditorCtor;

    private static Class<?> packetInUpdateSignClass;
    private static Field packetInLinesField;
    private static Method componentPlainTextMethod;
    private static Method componentGetTextMethod;

    private SignGui() {}

    @SuppressWarnings("deprecation")
    public static boolean open(NickBookPlugin plugin, Player player, Consumer<String> callback) {
        if (player == null || !player.isOnline() || broken) {
            return false;
        }
        // PacketPlayInUpdateSign interception requires our Netty handler to be active on this player.
        if (!CommandTabHook.isInjected(player)) {
            return false;
        }
        try {
            if (!initialized) {
                init(plugin, player);
            }
            if (broken) {
                return false;
            }

            Location playerLoc = player.getLocation();
            int x = playerLoc.getBlockX();
            int y = 0;
            int z = playerLoc.getBlockZ();
            Location signLoc = new Location(playerLoc.getWorld(), x, y, z);
            Block realBlock = signLoc.getBlock();
            Material origType = realBlock.getType();
            byte origData = realBlock.getData();

            pending.put(player.getUniqueId(), new PendingSign(signLoc, origType, origData, callback));

            // Send virtual sign + Hypixel-style prompt lines + open editor packet.
            player.sendBlockChange(signLoc, Material.SIGN_POST, (byte) 0);
            player.sendSignChange(signLoc, new String[]{
                    "",
                    POINTER_LINE,
                    "Enter your",
                    "username here"
            });

            Object pos = blockPositionCtor.newInstance(x, y, z);
            Object openPacket = openSignEditorCtor.newInstance(pos);
            Object handle = craftPlayerGetHandle.invoke(player);
            Object connection = playerConnectionField.get(handle);
            sendPacket.invoke(connection, openPacket);
            return true;
        } catch (Throwable ex) {
            pending.remove(player.getUniqueId());
            plugin.getLogger().log(Level.WARNING, "[NickBook] Could not open Sign GUI for " + player.getName(), ex);
            return false;
        }
    }

    @SuppressWarnings("deprecation")
    public static boolean handleInboundPacket(NickBookPlugin plugin, Player player, Object packet) {
        if (!initialized || broken || player == null || packet == null) {
            return false;
        }
        if (!packetInUpdateSignClass.isInstance(packet)) {
            return false;
        }
        PendingSign entry = pending.remove(player.getUniqueId());
        if (entry == null) {
            return false;
        }

        // Ignore stale entries older than 5 minutes.
        if (System.currentTimeMillis() - entry.createdAt > 300000L) {
            return false;
        }

        String entered = extractTypedName(packet);
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (!player.isOnline()) {
                return;
            }
            try {
                player.sendBlockChange(entry.location, entry.originalType, entry.originalData);
            } catch (Throwable ignored) {
            }
            entry.callback.accept(entered);
        });
        return true;
    }

    public static void cancel(UUID uuid) {
        pending.remove(uuid);
    }

    public static void clearAll() {
        pending.clear();
    }

    private static String extractTypedName(Object packet) {
        try {
            Object raw = packetInLinesField.get(packet);
            String[] lines = new String[4];
            if (raw instanceof String[]) {
                String[] arr = (String[]) raw;
                for (int i = 0; i < Math.min(4, arr.length); i++) {
                    lines[i] = arr[i] == null ? "" : arr[i].trim();
                }
            } else if (raw instanceof Object[]) {
                Object[] arr = (Object[]) raw;
                for (int i = 0; i < Math.min(4, arr.length); i++) {
                    lines[i] = componentToString(arr[i]).trim();
                }
            }

            if (lines[0] != null && !lines[0].isEmpty() && !POINTER_LINE.equals(lines[0])) {
                return lines[0];
            }
            if (lines[1] != null && !lines[1].isEmpty() && !POINTER_LINE.equals(lines[1])) {
                return lines[1];
            }
            return "";
        } catch (Throwable ignored) {
            return "";
        }
    }

    private static String componentToString(Object component) {
        if (component == null) {
            return "";
        }
        if (component instanceof String) {
            return (String) component;
        }
        try {
            if (componentPlainTextMethod != null) {
                Object val = componentPlainTextMethod.invoke(component);
                if (val != null) {
                    return val.toString();
                }
            }
        } catch (Throwable ignored) {
        }
        try {
            if (componentGetTextMethod != null) {
                Object val = componentGetTextMethod.invoke(component);
                if (val != null) {
                    return val.toString();
                }
            }
        } catch (Throwable ignored) {
        }
        return component.toString();
    }

    private static synchronized void init(NickBookPlugin plugin, Player sample) {
        if (initialized) {
            return;
        }
        try {
            String version = sample.getServer().getClass().getPackage().getName().split("\\.")[3];
            String nms = "net.minecraft.server." + version + ".";
            String obc = "org.bukkit.craftbukkit." + version + ".";

            Class<?> craftPlayerClass = Class.forName(obc + "entity.CraftPlayer");
            Class<?> entityPlayerClass = Class.forName(nms + "EntityPlayer");
            Class<?> playerConnectionClass = Class.forName(nms + "PlayerConnection");
            Class<?> packetClass = Class.forName(nms + "Packet");
            Class<?> blockPositionClass = Class.forName(nms + "BlockPosition");
            Class<?> openSignClass = Class.forName(nms + "PacketPlayOutOpenSignEditor");
            Class<?> chatComponentClass = Class.forName(nms + "IChatBaseComponent");

            packetInUpdateSignClass = Class.forName(nms + "PacketPlayInUpdateSign");

            craftPlayerGetHandle = craftPlayerClass.getMethod("getHandle");
            playerConnectionField = entityPlayerClass.getField("playerConnection");
            sendPacket = playerConnectionClass.getMethod("sendPacket", packetClass);
            blockPositionCtor = blockPositionClass.getConstructor(int.class, int.class, int.class);
            openSignEditorCtor = openSignClass.getConstructor(blockPositionClass);

            Class<?> componentArrayClass = java.lang.reflect.Array.newInstance(chatComponentClass, 0).getClass();
            packetInLinesField = findFieldOfType(packetInUpdateSignClass, componentArrayClass);
            if (packetInLinesField == null) {
                packetInLinesField = findFieldOfType(packetInUpdateSignClass, String[].class);
            }
            if (packetInLinesField == null) {
                throw new NoSuchFieldException("No lines array field found in PacketPlayInUpdateSign");
            }

            try {
                componentPlainTextMethod = chatComponentClass.getMethod("c");
            } catch (NoSuchMethodException ignored) {
                componentPlainTextMethod = null;
            }
            try {
                componentGetTextMethod = chatComponentClass.getMethod("getText");
            } catch (NoSuchMethodException ignored) {
                componentGetTextMethod = null;
            }

            initialized = true;
        } catch (Throwable ex) {
            broken = true;
            initialized = true;
            plugin.getLogger().log(Level.WARNING, "[NickBook] Virtual Sign GUI unavailable; custom names will use chat input.", ex);
        }
    }

    private static Field findFieldOfType(Class<?> owner, Class<?> type) {
        Class<?> cur = owner;
        while (cur != null) {
            for (Field f : cur.getDeclaredFields()) {
                if (f.getType() == type) {
                    f.setAccessible(true);
                    return f;
                }
            }
            cur = cur.getSuperclass();
        }
        return null;
    }
}
