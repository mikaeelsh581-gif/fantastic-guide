package com.mikaeel.nickbook.hook;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.lang.reflect.Method;

public final class LuckPermsHook {
    private static boolean initialized;
    private static boolean broken;
    private static Method providerGet;
    private static Method getPlayerAdapter;
    private static Method getMetaData;
    private static Method getPrefix;
    private static Method getSuffix;

    private LuckPermsHook() {}

    public static String prefix(Player player) {
        return meta(player, true);
    }

    public static String suffix(Player player) {
        return meta(player, false);
    }

    private static String meta(Player player, boolean wantPrefix) {
        if (broken || player == null || Bukkit.getPluginManager().getPlugin("LuckPerms") == null) {
            return "";
        }
        try {
            if (!initialized) {
                init();
            }
            Object lp = providerGet.invoke(null);
            if (lp == null) {
                return "";
            }
            Object adapter = getPlayerAdapter.invoke(lp, Player.class);
            Object meta = getMetaData.invoke(adapter, player);
            if (meta == null) {
                return "";
            }
            Object value = wantPrefix ? getPrefix.invoke(meta) : getSuffix.invoke(meta);
            return value == null ? "" : value.toString();
        } catch (Throwable t) {
            return "";
        }
    }

    private static synchronized void init() throws Exception {
        if (initialized) {
            return;
        }
        try {
            Class<?> providerClass = Class.forName("net.luckperms.api.LuckPermsProvider");
            Class<?> lpClass = Class.forName("net.luckperms.api.LuckPerms");
            Class<?> adapterClass = Class.forName("net.luckperms.api.platform.PlayerAdapter");
            Class<?> metaClass = Class.forName("net.luckperms.api.cacheddata.CachedMetaData");

            providerGet = providerClass.getMethod("get");
            getPlayerAdapter = lpClass.getMethod("getPlayerAdapter", Class.class);
            getMetaData = adapterClass.getMethod("getMetaData", Object.class);
            getPrefix = metaClass.getMethod("getPrefix");
            getSuffix = metaClass.getMethod("getSuffix");
            initialized = true;
        } catch (Exception ex) {
            broken = true;
            throw ex;
        }
    }
}
