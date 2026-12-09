package com.mikaeel.nickbook.ui;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import java.util.logging.Level;

public final class LegacyBook {
    private static boolean initialized;
    private static boolean broken;

    private static Method asNmsCopy;
    private static Constructor<?> nbtCompoundCtor;
    private static Constructor<?> nbtListCtor;
    private static Constructor<?> nbtStringCtor;
    private static Constructor<?> nbtByteCtor;
    private static Method nbtListAdd;
    private static Method nbtCompoundSet;
    private static Method nmsItemSetTag;

    private static Method craftPlayerGetHandle;
    private static Field playerConnectionField;
    private static Method sendPacket;

    private static Constructor<?> setSlotCtor;
    private static Constructor<?> customPayloadCtor;
    private static Constructor<?> packetDataSerializerCtor;
    private static Method unpooledBuffer;

    private LegacyBook() {}

    public static void open(Player player, List<String> pages) {
        if (broken) {
            player.sendMessage("\u00A7cBook GUI is unavailable on this server version.");
            return;
        }
        try {
            if (!initialized) {
                init(player);
            }

            Object nmsBook = asNmsCopy.invoke(null, new ItemStack(Material.WRITTEN_BOOK));
            Object tag = nbtCompoundCtor.newInstance();
            Object pageList = nbtListCtor.newInstance();
            for (String page : pages) {
                nbtListAdd.invoke(pageList, nbtStringCtor.newInstance(page));
            }
            nbtCompoundSet.invoke(tag, "pages", pageList);
            nbtCompoundSet.invoke(tag, "title", nbtStringCtor.newInstance("Nick Setup"));
            nbtCompoundSet.invoke(tag, "author", nbtStringCtor.newInstance("NickBook"));
            nbtCompoundSet.invoke(tag, "resolved", nbtByteCtor.newInstance((byte) 1));
            nmsItemSetTag.invoke(nmsBook, tag);

            int hotbarSlot = player.getInventory().getHeldItemSlot();
            int packetSlot = 36 + hotbarSlot;
            ItemStack oldItem = player.getInventory().getItem(hotbarSlot);
            Object nmsOld = (oldItem == null) ? null : asNmsCopy.invoke(null, oldItem);

            Object handle = craftPlayerGetHandle.invoke(player);
            Object connection = playerConnectionField.get(handle);

            // Send virtual book directly via packets so client definitely holds the book when MC|BOpen arrives.
            Object fakeSlotPacket = setSlotCtor.newInstance(0, packetSlot, nmsBook);
            Object emptyBuf = unpooledBuffer.invoke(null, 0);
            Object serializer = packetDataSerializerCtor.newInstance(emptyBuf);
            Object openBookPacket = customPayloadCtor.newInstance("MC|BOpen", serializer);
            Object restoreSlotPacket = setSlotCtor.newInstance(0, packetSlot, nmsOld);

            sendPacket.invoke(connection, fakeSlotPacket);
            sendPacket.invoke(connection, openBookPacket);
            sendPacket.invoke(connection, restoreSlotPacket);
        } catch (Throwable ex) {
            Bukkit.getLogger().log(Level.WARNING, "[NickBook] Failed to open virtual book packet", ex);
            player.sendMessage("\u00A7cYour server does not expose the 1.8.8 book packet.");
        }
    }

    private static synchronized void init(Player player) throws Exception {
        if (initialized) {
            return;
        }
        try {
            String version = player.getServer().getClass().getPackage().getName().split("\\.")[3];
            String nms = "net.minecraft.server." + version + ".";
            String obc = "org.bukkit.craftbukkit." + version + ".";

            Class<?> craftItemStack = Class.forName(obc + "inventory.CraftItemStack");
            Class<?> craftPlayer = Class.forName(obc + "entity.CraftPlayer");
            Class<?> nmsItemStack = Class.forName(nms + "ItemStack");
            Class<?> nbtBase = Class.forName(nms + "NBTBase");
            Class<?> nbtCompound = Class.forName(nms + "NBTTagCompound");
            Class<?> nbtList = Class.forName(nms + "NBTTagList");
            Class<?> nbtString = Class.forName(nms + "NBTTagString");
            Class<?> nbtByte = Class.forName(nms + "NBTTagByte");
            Class<?> packetClass = Class.forName(nms + "Packet");
            Class<?> setSlotClass = Class.forName(nms + "PacketPlayOutSetSlot");
            Class<?> customPayloadClass = Class.forName(nms + "PacketPlayOutCustomPayload");
            Class<?> serializerClass = Class.forName(nms + "PacketDataSerializer");
            Class<?> entityPlayerClass = Class.forName(nms + "EntityPlayer");
            Class<?> playerConnectionClass = Class.forName(nms + "PlayerConnection");
            Class<?> unpooledClass = Class.forName("io.netty.buffer.Unpooled");
            Class<?> byteBufClass = Class.forName("io.netty.buffer.ByteBuf");

            asNmsCopy = craftItemStack.getMethod("asNMSCopy", ItemStack.class);
            nbtCompoundCtor = nbtCompound.getConstructor();
            nbtListCtor = nbtList.getConstructor();
            nbtStringCtor = nbtString.getConstructor(String.class);
            nbtByteCtor = nbtByte.getConstructor(byte.class);
            nbtListAdd = nbtList.getMethod("add", nbtBase);
            nbtCompoundSet = nbtCompound.getMethod("set", String.class, nbtBase);
            nmsItemSetTag = nmsItemStack.getMethod("setTag", nbtCompound);

            craftPlayerGetHandle = craftPlayer.getMethod("getHandle");
            playerConnectionField = entityPlayerClass.getField("playerConnection");
            sendPacket = playerConnectionClass.getMethod("sendPacket", packetClass);

            setSlotCtor = setSlotClass.getConstructor(int.class, int.class, nmsItemStack);
            customPayloadCtor = customPayloadClass.getConstructor(String.class, serializerClass);
            packetDataSerializerCtor = serializerClass.getConstructor(byteBufClass);
            unpooledBuffer = unpooledClass.getMethod("buffer", int.class);

            initialized = true;
        } catch (Exception ex) {
            broken = true;
            throw ex;
        }
    }

    public static String page(String body) {
        return "{\"text\":\"" + escape(body) + "\",\"color\":\"black\"}";
    }

    public static String text(String content, String color, boolean bold, boolean underlined) {
        return "{\"text\":\"" + escape(content)
                + "\",\"color\":\"" + color
                + "\",\"bold\":" + bold
                + ",\"underlined\":" + underlined + "}";
    }

    public static String option(String text, String command, String hover, String color) {
        return styledOption(text, command, hover, color, false, false);
    }

    public static String styledOption(String text, String command, String hover, String color, boolean bold, boolean underlined) {
        return "{\"text\":\"" + escape(text)
                + "\",\"color\":\"" + color
                + "\",\"bold\":" + bold
                + ",\"underlined\":" + underlined
                + ",\"clickEvent\":{\"action\":\"run_command\",\"value\":\"" + escape(command)
                + "\"},\"hoverEvent\":{\"action\":\"show_text\",\"value\":{\"text\":\"" + escape(hover)
                + "\",\"color\":\"white\"}}}";
    }

    /**
     * Builds a clickable Hypixel-style option with multiple colored segments (e.g. black arrow + green VIP + gold +).
     */
    public static String richOption(String command, String hover, String... segments) {
        StringBuilder b = new StringBuilder("{\"text\":\"\",\"bold\":false,\"underlined\":false,\"clickEvent\":{\"action\":\"run_command\",\"value\":\"");
        b.append(escape(command));
        b.append("\"},\"hoverEvent\":{\"action\":\"show_text\",\"value\":{\"text\":\"");
        b.append(escape(hover));
        b.append("\",\"color\":\"white\"}},\"extra\":[");
        for (int i = 0; i < segments.length; i++) {
            if (i > 0) {
                b.append(',');
            }
            b.append(segments[i]);
        }
        return b.append("]}").toString();
    }

    public static String compose(String... components) {
        StringBuilder b = new StringBuilder("{\"text\":\"\",\"extra\":[");
        for (int i = 0; i < components.length; i++) {
            if (i > 0) {
                b.append(',');
            }
            b.append(components[i]);
        }
        return b.append("]}").toString();
    }

    public static String escape(String value) {
        return value
                .replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\r", "")
                .replace("\n", "\\n");
    }
}
