package com.mikaeel.nickbook.util;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.logging.Level;

public final class ActionBar {
    // Exact spec: &fYou are currently &cNICKED
    public static final String NICKED_JSON =
            "{\"text\":\"You are currently \",\"color\":\"white\",\"extra\":[{\"text\":\"NICKED\",\"color\":\"red\"}]}";
    private static final String CLEAR_JSON = "{\"text\":\"\"}";

    private static boolean initialized;
    private static boolean broken;
    private static Method serialize;
    private static Constructor<?> packetCtor;
    private static Method getHandle;
    private static Field playerConnectionField;
    private static Method sendPacket;

    private ActionBar() {}

    public static void sendNicked(Player player) {
        send(player, NICKED_JSON);
    }

    public static void clear(Player player) {
        send(player, CLEAR_JSON);
    }

    public static void send(Player player, String json) {
        if (broken || player == null || !player.isOnline()) {
            return;
        }
        try {
            if (!initialized) {
                init(player);
            }
            Object component = serialize.invoke(null, json);
            Object packet = packetCtor.newInstance(component, (byte) 2);
            Object handle = getHandle.invoke(player);
            Object connection = playerConnectionField.get(handle);
            sendPacket.invoke(connection, packet);
        } catch (Throwable ex) {
            broken = true;
            Bukkit.getLogger().log(Level.WARNING, "[NickBook] ActionBar reflection failed; disabling action bar.", ex);
        }
    }

    private static synchronized void init(Player player) throws Exception {
        if (initialized) {
            return;
        }
        String version = player.getServer().getClass().getPackage().getName().split("\\.")[3];
        String nms = "net.minecraft.server." + version + ".";
        String obc = "org.bukkit.craftbukkit." + version + ".";

        Class<?> base = Class.forName(nms + "IChatBaseComponent");
        Class<?> serializer = Class.forName(nms + "IChatBaseComponent$ChatSerializer");
        Class<?> chatPacket = Class.forName(nms + "PacketPlayOutChat");
        Class<?> packetClass = Class.forName(nms + "Packet");
        Class<?> craftPlayer = Class.forName(obc + "entity.CraftPlayer");
        Class<?> entityPlayer = Class.forName(nms + "EntityPlayer");
        Class<?> playerConnection = Class.forName(nms + "PlayerConnection");

        serialize = serializer.getMethod("a", String.class);
        packetCtor = chatPacket.getConstructor(base, byte.class);
        getHandle = craftPlayer.getMethod("getHandle");
        playerConnectionField = entityPlayer.getField("playerConnection");
        sendPacket = playerConnection.getMethod("sendPacket", packetClass);
        initialized = true;
    }
}
