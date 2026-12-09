package com.mikaeel.nickbook.hook;

import com.mikaeel.nickbook.NickBookPlugin;
import com.mikaeel.nickbook.service.NickService;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Zero-dependency reflection hook into NEZNAMY TAB API (v4/v5/v6).
 * Resolves all methods via public API interfaces so Java 17 never blocks calls on non-public impl classes.
 */
public final class TabHook {
    private static boolean available;
    private static boolean eventsRegistered;
    private static boolean loggedApplyError;

    private static NickBookPlugin pluginRef;
    private static Method getInstance;
    private static Method getPlayerByUuid;
    private static Method getTabListFormatManager;
    private static Method getNameTagManager;
    private static Class<?> tabPlayerClass;
    private static Class<?> tabListManagerInterface;
    private static Class<?> nameTagManagerInterface;
    private static Class<?> unlimitedNameTagInterface;

    private static Method tabSetPrefix;
    private static Method tabSetName;
    private static Method tabSetSuffix;
    private static Method tagSetPrefix;
    private static Method tagSetSuffix;
    private static Method tagHideNameTag;
    private static Method tagShowNameTag;
    private static Method unlimitedSetName;
    private static Method unlimitedSetLine;
    private static Method setExpectedProfileName;

    private TabHook() {}

    public static boolean isAvailable() {
        return available;
    }

    public static synchronized boolean init(NickBookPlugin plugin, NickService service) {
        pluginRef = plugin;
        if (available && eventsRegistered) {
            return true;
        }
        if (Bukkit.getPluginManager().getPlugin("TAB") == null) {
            return false;
        }
        try {
            Class<?> tabApiClass = Class.forName("me.neznamy.tab.api.TabAPI");
            tabPlayerClass = Class.forName("me.neznamy.tab.api.TabPlayer");
            getInstance = tabApiClass.getMethod("getInstance");
            getPlayerByUuid = tabApiClass.getMethod("getPlayer", UUID.class);
            getTabListFormatManager = tabApiClass.getMethod("getTabListFormatManager");
            getNameTagManager = tabApiClass.getMethod("getNameTagManager");

            tabListManagerInterface = getTabListFormatManager.getReturnType();
            nameTagManagerInterface = getNameTagManager.getReturnType();

            tabSetPrefix = findInterfaceMethod(tabListManagerInterface, "setPrefix", tabPlayerClass, String.class);
            tabSetName = findInterfaceMethod(tabListManagerInterface, "setName", tabPlayerClass, String.class);
            tabSetSuffix = findInterfaceMethod(tabListManagerInterface, "setSuffix", tabPlayerClass, String.class);

            tagSetPrefix = findInterfaceMethod(nameTagManagerInterface, "setPrefix", tabPlayerClass, String.class);
            tagSetSuffix = findInterfaceMethod(nameTagManagerInterface, "setSuffix", tabPlayerClass, String.class);
            tagHideNameTag = findInterfaceMethod(nameTagManagerInterface, "hideNameTag", tabPlayerClass);
            tagShowNameTag = findInterfaceMethod(nameTagManagerInterface, "showNameTag", tabPlayerClass);

            setExpectedProfileName = findInterfaceMethod(tabPlayerClass, "setExpectedProfileName", String.class);

            try {
                unlimitedNameTagInterface = Class.forName("me.neznamy.tab.api.nametag.UnlimitedNameTagManager");
                unlimitedSetName = findInterfaceMethod(unlimitedNameTagInterface, "setName", tabPlayerClass, String.class);
                unlimitedSetLine = findInterfaceMethod(unlimitedNameTagInterface, "setLine", tabPlayerClass, String.class, String.class);
            } catch (Throwable ignored) {
                unlimitedNameTagInterface = null;
                unlimitedSetName = null;
                unlimitedSetLine = null;
            }

            Object api = getInstance.invoke(null);
            if (api == null) {
                return false;
            }

            available = true;
            if (!eventsRegistered) {
                registerEvents(plugin, service, api);
                eventsRegistered = true;
            }
            plugin.getLogger().info("Hooked into TAB API (tablist, nametag, profile sync, and subtitle clearing enabled).");
            return true;
        } catch (Throwable t) {
            plugin.getLogger().warning("TAB API hook could not initialize (" + t.getClass().getSimpleName() + ": " + t.getMessage() + "). Falling back to Bukkit tablist + %nickbook_...% placeholders.");
            return false;
        }
    }

    public static void apply(Player player, String prefix, String nick, boolean hideNametag, List<String> hiddenLines) {
        if (!available || player == null) {
            return;
        }
        try {
            Object api = getInstance.invoke(null);
            if (api == null) {
                return;
            }
            Object tabPlayer = getPlayerByUuid.invoke(api, player.getUniqueId());
            if (tabPlayer == null) {
                return;
            }

            // Tell TAB the player's GameProfile name changed (supported on TAB v4/v5/v6).
            invokeMethod(setExpectedProfileName, tabPlayer, nick);

            Object tabManager = getTabListFormatManager.invoke(api);
            if (tabManager != null) {
                invokeMethod(tabSetPrefix, tabManager, tabPlayer, prefix);
                invokeMethod(tabSetName, tabManager, tabPlayer, nick);
                invokeMethod(tabSetSuffix, tabManager, tabPlayer, "");
            }

            Object tagManager = getNameTagManager.invoke(api);
            if (tagManager != null) {
                invokeMethod(tagSetPrefix, tagManager, tabPlayer, prefix);
                invokeMethod(tagSetSuffix, tagManager, tabPlayer, "");

                if (unlimitedNameTagInterface != null && unlimitedNameTagInterface.isInstance(tagManager)) {
                    invokeMethod(unlimitedSetName, tagManager, tabPlayer, nick);
                    if (hiddenLines != null) {
                        for (String line : hiddenLines) {
                            if (line != null && !line.trim().isEmpty()) {
                                invokeMethod(unlimitedSetLine, tagManager, tabPlayer, line.trim(), "");
                            }
                        }
                    }
                }

                if (hideNametag) {
                    invokeMethod(tagHideNameTag, tagManager, tabPlayer);
                } else {
                    invokeMethod(tagShowNameTag, tagManager, tabPlayer);
                }
            }
        } catch (Throwable t) {
            if (!loggedApplyError && pluginRef != null) {
                loggedApplyError = true;
                pluginRef.getLogger().warning("TAB API update warning: " + t.getClass().getSimpleName() + ": " + t.getMessage());
            }
        }
    }

    public static void reset(Player player, String realName, List<String> hiddenLines) {
        if (!available || player == null) {
            return;
        }
        try {
            Object api = getInstance.invoke(null);
            if (api == null) {
                return;
            }
            Object tabPlayer = getPlayerByUuid.invoke(api, player.getUniqueId());
            if (tabPlayer == null) {
                return;
            }

            if (realName != null && !realName.isEmpty()) {
                invokeMethod(setExpectedProfileName, tabPlayer, realName);
            }

            Object tabManager = getTabListFormatManager.invoke(api);
            if (tabManager != null) {
                invokeMethod(tabSetPrefix, tabManager, tabPlayer, null);
                invokeMethod(tabSetName, tabManager, tabPlayer, null);
                invokeMethod(tabSetSuffix, tabManager, tabPlayer, null);
            }

            Object tagManager = getNameTagManager.invoke(api);
            if (tagManager != null) {
                invokeMethod(tagSetPrefix, tagManager, tabPlayer, null);
                invokeMethod(tagSetSuffix, tagManager, tabPlayer, null);
                if (unlimitedNameTagInterface != null && unlimitedNameTagInterface.isInstance(tagManager)) {
                    invokeMethod(unlimitedSetName, tagManager, tabPlayer, null);
                    if (hiddenLines != null) {
                        for (String line : hiddenLines) {
                            if (line != null && !line.trim().isEmpty()) {
                                invokeMethod(unlimitedSetLine, tagManager, tabPlayer, line.trim(), null);
                            }
                        }
                    }
                }
                invokeMethod(tagShowNameTag, tagManager, tabPlayer);
            }
        } catch (Throwable ignored) {
            // Keep server safe if TAB is mid-reload.
        }
    }

    private static Method findInterfaceMethod(Class<?> iface, String name, Class<?>... params) {
        if (iface == null) {
            return null;
        }
        try {
            return iface.getMethod(name, params);
        } catch (NoSuchMethodException ignored) {
            return null;
        }
    }

    private static void invokeMethod(Method method, Object target, Object... args) {
        if (method == null || target == null) {
            return;
        }
        try {
            method.invoke(target, args);
        } catch (Throwable ignored) {
        }
    }

    private static void registerEvents(NickBookPlugin plugin, NickService service, Object api) {
        try {
            Method getEventBus = api.getClass().getMethod("getEventBus");
            Object eventBus = getEventBus.invoke(api);
            if (eventBus == null) {
                return;
            }
            Class<?> eventBusInterface = getEventBus.getReturnType();

            // Re-apply when TAB finishes loading a player asynchronously on join.
            Class<?> playerLoadEvent = Class.forName("me.neznamy.tab.api.event.player.PlayerLoadEvent");
            Method getEventPlayer = playerLoadEvent.getMethod("getPlayer");
            Method getUniqueId = tabPlayerClass.getMethod("getUniqueId");
            registerEvent(eventBusInterface, eventBus, playerLoadEvent, event -> {
                try {
                    Object tabPlayer = getEventPlayer.invoke(event);
                    if (tabPlayer == null) {
                        return;
                    }
                    UUID uuid = (UUID) getUniqueId.invoke(tabPlayer);
                    if (uuid == null) {
                        return;
                    }
                    Bukkit.getScheduler().runTask(plugin, () -> {
                        Player online = Bukkit.getPlayer(uuid);
                        if (online != null && service.isNicked(online)) {
                            service.applyTab(online);
                        }
                    });
                } catch (Throwable ignored) {
                }
            });

            // Re-apply to all online nicked players after /tab reload.
            Class<?> tabLoadEvent = Class.forName("me.neznamy.tab.api.event.plugin.TabLoadEvent");
            registerEvent(eventBusInterface, eventBus, tabLoadEvent, event -> Bukkit.getScheduler().runTask(plugin, () -> {
                for (Player online : Bukkit.getOnlinePlayers()) {
                    if (service.isNicked(online)) {
                        service.applyTab(online);
                    }
                }
            }));
        } catch (Throwable t) {
            plugin.getLogger().warning("TAB event subscription skipped: " + t.getMessage());
        }
    }

    private static void registerEvent(Class<?> eventBusInterface, Object eventBus, Class<?> eventClass, final Consumer<Object> callback) throws Exception {
        for (Method m : eventBusInterface.getMethods()) {
            if ("register".equals(m.getName())
                    && m.getParameterTypes().length == 2
                    && m.getParameterTypes()[0] == Class.class) {
                Class<?> handlerType = m.getParameterTypes()[1];
                Object proxy = Proxy.newProxyInstance(
                        handlerType.getClassLoader(),
                        new Class<?>[]{handlerType},
                        new InvocationHandler() {
                            @Override
                            public Object invoke(Object proxyObj, Method method, Object[] args) {
                                String name = method.getName();
                                if ("equals".equals(name)) {
                                    return proxyObj == args[0];
                                }
                                if ("hashCode".equals(name)) {
                                    return System.identityHashCode(proxyObj);
                                }
                                if ("toString".equals(name)) {
                                    return "NickBookTabEventHandler";
                                }
                                if (args != null && args.length == 1) {
                                    callback.accept(args[0]);
                                }
                                return null;
                            }
                        }
                );
                m.invoke(eventBus, eventClass, proxy);
                return;
            }
        }
    }
}
