package com.mikaeel.nickbook.hook;

import com.mikaeel.nickbook.NickBookPlugin;
import com.mikaeel.nickbook.service.NickService;
import com.mikaeel.nickbook.ui.SignGui;
import org.bukkit.entity.Player;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.net.SocketAddress;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

/**
 * Zero-dependency reflection Netty interceptor for 1.8.8:
 * 1) OP real-name command tab completion (OPs see real usernames; non-OPs see fake nicks).
 * 2) Virtual Sign GUI input capture (PacketPlayInUpdateSign) for custom nicknames.
 */
public final class CommandTabHook {
    private static final String HANDLER_NAME = "nickbook_cmd_tab";
    private static final Map<UUID, String> lastTabInput = new ConcurrentHashMap<UUID, String>();
    private static final Set<UUID> injectedPlayers = Collections.newSetFromMap(new ConcurrentHashMap<UUID, Boolean>());

    private static boolean initialized;
    private static boolean broken;

    private static Method craftPlayerGetHandle;
    private static Field playerConnectionField;
    private static Field networkManagerField;
    private static Field channelField;
    private static Method channelPipelineMethod;
    private static Method pipelineGetMethod;
    private static Method pipelineRemoveMethod;
    private static Method pipelineAddBeforeMethod;

    private static Class<?> inboundHandlerClass;
    private static Class<?> outboundHandlerClass;
    private static Class<?> packetInTabClass;
    private static Class<?> packetOutTabClass;
    private static Field packetInTextField;
    private static Field packetOutArrayField;

    private static Method ctxFireChannelRegistered;
    private static Method ctxFireChannelUnregistered;
    private static Method ctxFireChannelActive;
    private static Method ctxFireChannelInactive;
    private static Method ctxFireChannelRead;
    private static Method ctxFireChannelReadComplete;
    private static Method ctxFireUserEventTriggered;
    private static Method ctxFireChannelWritabilityChanged;
    private static Method ctxFireExceptionCaught;
    private static Method ctxBind;
    private static Method ctxConnect;
    private static Method ctxDisconnect;
    private static Method ctxClose;
    private static Method ctxDeregister;
    private static Method ctxRead;
    private static Method ctxWrite;
    private static Method ctxFlush;

    private CommandTabHook() {}

    public static boolean isInjected(Player player) {
        return player != null && !broken && injectedPlayers.contains(player.getUniqueId());
    }

    public static void inject(NickBookPlugin plugin, NickService service, Player player) {
        if (player == null || broken) {
            return;
        }
        try {
            if (!initialized) {
                init(plugin, player);
            }
            if (broken) {
                return;
            }
            Object pipeline = getPipeline(player);
            if (pipeline == null) {
                return;
            }
            if (pipelineGetMethod.invoke(pipeline, HANDLER_NAME) != null) {
                pipelineRemoveMethod.invoke(pipeline, HANDLER_NAME);
            }
            if (pipelineGetMethod.invoke(pipeline, "packet_handler") == null) {
                return;
            }
            Object handler = createHandler(plugin, service, player);
            pipelineAddBeforeMethod.invoke(pipeline, "packet_handler", HANDLER_NAME, handler);
            injectedPlayers.add(player.getUniqueId());
        } catch (Throwable t) {
            plugin.getLogger().log(Level.WARNING, "[NickBook] Could not attach packet hook for " + player.getName(), t);
        }
    }

    public static void uninject(Player player) {
        if (player == null) {
            return;
        }
        UUID uuid = player.getUniqueId();
        lastTabInput.remove(uuid);
        injectedPlayers.remove(uuid);
        SignGui.cancel(uuid);
        if (!initialized || broken) {
            return;
        }
        try {
            Object pipeline = getPipeline(player);
            if (pipeline != null && pipelineGetMethod.invoke(pipeline, HANDLER_NAME) != null) {
                pipelineRemoveMethod.invoke(pipeline, HANDLER_NAME);
            }
        } catch (Throwable ignored) {
            // Channel may already be closed on disconnect.
        }
    }

    public static void clearAll() {
        lastTabInput.clear();
        injectedPlayers.clear();
        SignGui.clearAll();
    }

    private static Object getPipeline(Player player) throws Exception {
        Object handle = craftPlayerGetHandle.invoke(player);
        Object connection = playerConnectionField.get(handle);
        if (connection == null) {
            return null;
        }
        Object networkManager = networkManagerField.get(connection);
        if (networkManager == null) {
            return null;
        }
        Object channel = channelField.get(networkManager);
        if (channel == null) {
            return null;
        }
        return channelPipelineMethod.invoke(channel);
    }

    private static Object createHandler(final NickBookPlugin plugin, final NickService service, final Player player) {
        final UUID playerUuid = player.getUniqueId();
        ClassLoader loader = inboundHandlerClass.getClassLoader();
        return Proxy.newProxyInstance(
                loader,
                new Class<?>[]{inboundHandlerClass, outboundHandlerClass},
                new InvocationHandler() {
                    @Override
                    public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
                        String name = method.getName();
                        if ("equals".equals(name)) {
                            return proxy == args[0];
                        }
                        if ("hashCode".equals(name)) {
                            return System.identityHashCode(proxy);
                        }
                        if ("toString".equals(name)) {
                            return "NickBookPacketHandler[" + playerUuid + "]";
                        }
                        if ("handlerAdded".equals(name) || "handlerRemoved".equals(name)) {
                            return null;
                        }

                        Object ctx = args[0];
                        if ("channelRead".equals(name)) {
                            Object msg = args[1];
                            // Intercept virtual Sign GUI submission before vanilla PlayerConnection rejects it.
                            if (SignGui.handleInboundPacket(plugin, player, msg)) {
                                return null;
                            }
                            if (packetInTabClass.isInstance(msg)) {
                                try {
                                    String text = (String) packetInTextField.get(msg);
                                    if (text != null) {
                                        lastTabInput.put(playerUuid, text);
                                    }
                                } catch (Throwable ignored) {
                                }
                            }
                            ctxFireChannelRead.invoke(ctx, msg);
                            return null;
                        }

                        if ("write".equals(name)) {
                            Object msg = args[1];
                            Object promise = args[2];
                            if (packetOutTabClass.isInstance(msg)) {
                                try {
                                    transformTabComplete(service, player, msg);
                                } catch (Throwable ignored) {
                                }
                            }
                            ctxWrite.invoke(ctx, msg, promise);
                            return null;
                        }

                        if ("channelRegistered".equals(name)) {
                            ctxFireChannelRegistered.invoke(ctx);
                        } else if ("channelUnregistered".equals(name)) {
                            ctxFireChannelUnregistered.invoke(ctx);
                        } else if ("channelActive".equals(name)) {
                            ctxFireChannelActive.invoke(ctx);
                        } else if ("channelInactive".equals(name)) {
                            ctxFireChannelInactive.invoke(ctx);
                        } else if ("channelReadComplete".equals(name)) {
                            ctxFireChannelReadComplete.invoke(ctx);
                        } else if ("userEventTriggered".equals(name)) {
                            ctxFireUserEventTriggered.invoke(ctx, args[1]);
                        } else if ("channelWritabilityChanged".equals(name)) {
                            ctxFireChannelWritabilityChanged.invoke(ctx);
                        } else if ("exceptionCaught".equals(name)) {
                            ctxFireExceptionCaught.invoke(ctx, args[1]);
                        } else if ("bind".equals(name)) {
                            ctxBind.invoke(ctx, args[1], args[2]);
                        } else if ("connect".equals(name)) {
                            ctxConnect.invoke(ctx, args[1], args[2], args[3]);
                        } else if ("disconnect".equals(name)) {
                            ctxDisconnect.invoke(ctx, args[1]);
                        } else if ("close".equals(name)) {
                            ctxClose.invoke(ctx, args[1]);
                        } else if ("deregister".equals(name)) {
                            ctxDeregister.invoke(ctx, args[1]);
                        } else if ("read".equals(name)) {
                            ctxRead.invoke(ctx);
                        } else if ("flush".equals(name)) {
                            ctxFlush.invoke(ctx);
                        }
                        return null;
                    }
                }
        );
    }

    private static void transformTabComplete(NickService service, Player viewer, Object packet) throws Exception {
        if (!service.isOpCommandRealNameEnabled()) {
            return;
        }
        String input = lastTabInput.get(viewer.getUniqueId());
        if (input == null || !input.startsWith("/")) {
            return;
        }
        int lastSpace = input.lastIndexOf(' ');
        if (lastSpace < 0) {
            return;
        }

        // Do not alter /nick subcommand completions.
        String firstToken = input.substring(1, input.indexOf(' ')).toLowerCase(Locale.ROOT);
        int colon = firstToken.indexOf(':');
        if (colon >= 0 && colon + 1 < firstToken.length()) {
            firstToken = firstToken.substring(colon + 1);
        }
        if ("nick".equals(firstToken) || "nickname".equals(firstToken)
                || "realname".equals(firstToken) || "rn".equals(firstToken)
                || "nickcheck".equals(firstToken) || "checknick".equals(firstToken)
                || "nicklist".equals(firstToken)) {
            return;
        }

        String prefix = input.substring(lastSpace + 1);
        String[] current = (String[]) packetOutArrayField.get(packet);
        if (current == null) {
            current = new String[0];
        }

        boolean canSeeReal = service.canSeeRealNames(viewer);
        Set<String> updated = new LinkedHashSet<String>();
        boolean looksLikePlayerList = (current.length == 0);

        if (canSeeReal) {
            for (String item : current) {
                if (item == null) {
                    continue;
                }
                String real = service.findRealNameByNick(item);
                if (real != null) {
                    updated.add(real);
                    looksLikePlayerList = true;
                } else {
                    updated.add(item);
                    if (service.isKnownOnlineName(item)) {
                        looksLikePlayerList = true;
                    }
                }
            }

            if (looksLikePlayerList) {
                List<String> matchingReal = service.getOnlineRealNamesMatching(prefix);
                for (String real : matchingReal) {
                    updated.add(real);
                }
            }
        } else {
            String lowerPrefix = prefix.toLowerCase(Locale.ROOT);
            for (String item : current) {
                if (item == null) {
                    continue;
                }
                String nick = service.findNickByRealName(item);
                if (nick != null) {
                    if (nick.toLowerCase(Locale.ROOT).startsWith(lowerPrefix)) {
                        updated.add(nick);
                    }
                } else {
                    updated.add(item);
                }
            }
        }

        List<String> sorted = new ArrayList<String>(updated);
        Collections.sort(sorted, String.CASE_INSENSITIVE_ORDER);
        packetOutArrayField.set(packet, sorted.toArray(new String[sorted.size()]));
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
            Class<?> networkManagerClass = Class.forName(nms + "NetworkManager");

            Class<?> channelClass = Class.forName("io.netty.channel.Channel");
            Class<?> pipelineClass = Class.forName("io.netty.channel.ChannelPipeline");
            Class<?> handlerClass = Class.forName("io.netty.channel.ChannelHandler");
            Class<?> ctxClass = Class.forName("io.netty.channel.ChannelHandlerContext");
            Class<?> promiseClass = Class.forName("io.netty.channel.ChannelPromise");

            inboundHandlerClass = Class.forName("io.netty.channel.ChannelInboundHandler");
            outboundHandlerClass = Class.forName("io.netty.channel.ChannelOutboundHandler");
            packetInTabClass = Class.forName(nms + "PacketPlayInTabComplete");
            packetOutTabClass = Class.forName(nms + "PacketPlayOutTabComplete");

            craftPlayerGetHandle = craftPlayerClass.getMethod("getHandle");
            playerConnectionField = entityPlayerClass.getField("playerConnection");
            networkManagerField = findFieldByNameOrType(playerConnectionClass, "networkManager", networkManagerClass);
            channelField = findFieldByNameOrType(networkManagerClass, "channel", channelClass);

            channelPipelineMethod = channelClass.getMethod("pipeline");
            pipelineGetMethod = pipelineClass.getMethod("get", String.class);
            pipelineRemoveMethod = pipelineClass.getMethod("remove", String.class);
            pipelineAddBeforeMethod = pipelineClass.getMethod("addBefore", String.class, String.class, handlerClass);

            packetInTextField = findFirstFieldOfType(packetInTabClass, String.class);
            packetOutArrayField = findFirstFieldOfType(packetOutTabClass, String[].class);

            ctxFireChannelRegistered = ctxClass.getMethod("fireChannelRegistered");
            ctxFireChannelUnregistered = ctxClass.getMethod("fireChannelUnregistered");
            ctxFireChannelActive = ctxClass.getMethod("fireChannelActive");
            ctxFireChannelInactive = ctxClass.getMethod("fireChannelInactive");
            ctxFireChannelRead = ctxClass.getMethod("fireChannelRead", Object.class);
            ctxFireChannelReadComplete = ctxClass.getMethod("fireChannelReadComplete");
            ctxFireUserEventTriggered = ctxClass.getMethod("fireUserEventTriggered", Object.class);
            ctxFireChannelWritabilityChanged = ctxClass.getMethod("fireChannelWritabilityChanged");
            ctxFireExceptionCaught = ctxClass.getMethod("fireExceptionCaught", Throwable.class);

            ctxBind = ctxClass.getMethod("bind", SocketAddress.class, promiseClass);
            ctxConnect = ctxClass.getMethod("connect", SocketAddress.class, SocketAddress.class, promiseClass);
            ctxDisconnect = ctxClass.getMethod("disconnect", promiseClass);
            ctxClose = ctxClass.getMethod("close", promiseClass);
            ctxDeregister = ctxClass.getMethod("deregister", promiseClass);
            ctxRead = ctxClass.getMethod("read");
            ctxWrite = ctxClass.getMethod("write", Object.class, promiseClass);
            ctxFlush = ctxClass.getMethod("flush");

            initialized = true;
            plugin.getLogger().info("Packet hook initialized (OP command tab-complete + Sign GUI).");
        } catch (Throwable ex) {
            broken = true;
            initialized = true;
            plugin.getLogger().log(Level.WARNING, "[NickBook] Netty packet hook unavailable on this server.", ex);
        }
    }

    private static Field findFieldByNameOrType(Class<?> owner, String preferredName, Class<?> expectedType) throws NoSuchFieldException {
        Class<?> cur = owner;
        while (cur != null) {
            try {
                Field f = cur.getDeclaredField(preferredName);
                f.setAccessible(true);
                return f;
            } catch (NoSuchFieldException ignored) {
                cur = cur.getSuperclass();
            }
        }
        cur = owner;
        while (cur != null) {
            for (Field f : cur.getDeclaredFields()) {
                if (expectedType.isAssignableFrom(f.getType())) {
                    f.setAccessible(true);
                    return f;
                }
            }
            cur = cur.getSuperclass();
        }
        throw new NoSuchFieldException("No field " + preferredName + " of type " + expectedType.getName() + " in " + owner.getName());
    }

    private static Field findFirstFieldOfType(Class<?> owner, Class<?> exactType) throws NoSuchFieldException {
        Class<?> cur = owner;
        while (cur != null) {
            for (Field f : cur.getDeclaredFields()) {
                if (f.getType() == exactType) {
                    f.setAccessible(true);
                    return f;
                }
            }
            cur = cur.getSuperclass();
        }
        throw new NoSuchFieldException("No field of type " + exactType.getName() + " in " + owner.getName());
    }
}
