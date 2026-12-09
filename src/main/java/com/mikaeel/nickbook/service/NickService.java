package com.mikaeel.nickbook.service;

import com.mikaeel.nickbook.NickBookPlugin;
import com.mikaeel.nickbook.hook.LuckPermsHook;
import com.mikaeel.nickbook.hook.TabHook;
import com.mikaeel.nickbook.model.NickProfile;
import com.mikaeel.nickbook.util.ActionBar;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.regex.Pattern;

public final class NickService {
    private static final Pattern VALID_USERNAME = Pattern.compile("^[A-Za-z0-9_]{3,16}$");
    private static final List<String> DEFAULT_PASSTHROUGH = Arrays.asList(
            "nick", "nickname", "realname", "rn", "nickcheck", "checknick", "nicklist",
            "lp", "luckperms", "perm", "perms",
            "ban", "unban", "pardon", "tempban", "ipban", "ban-ip",
            "whitelist", "op", "deop", "say", "me", "broadcast", "bc"
    );
    private static final List<String> DEFAULT_CHAT_COMMANDS = Arrays.asList(
            "msg", "tell", "w", "whisper", "m", "pm", "t",
            "emsg", "etell", "ewhisper", "kick", "ekick"
    );

    private static final class NickState {
        volatile String realName;
        volatile String rank;
        volatile String skin;
        volatile String previousSkin;
        volatile String name;
        volatile String previousName;
        volatile String candidate;
        volatile boolean active;
    }

    private final NickBookPlugin plugin;
    private final NickDisguise disguise;
    private final Map<UUID, NickState> cache = new ConcurrentHashMap<UUID, NickState>();
    private final Set<UUID> awaitingChatInput = Collections.newSetFromMap(new ConcurrentHashMap<UUID, Boolean>());

    public NickService(NickBookPlugin plugin, NickDisguise disguise) {
        this.plugin = plugin;
        this.disguise = disguise;
    }

    public void recordRealIdentity(Player player) {
        disguise.snapshotRealIdentity(player);
        NickState st = state(player);
        st.realName = disguise.getRealName(player);
    }

    private NickState state(Player player) {
        UUID uuid = player.getUniqueId();
        NickState existing = cache.get(uuid);
        if (existing != null) {
            return existing;
        }
        String path = "players." + uuid;
        FileConfiguration c = plugin.getConfig();
        String real = disguise.getRealName(player);
        NickState loaded = new NickState();
        loaded.realName = real;
        loaded.rank = c.getString(path + ".rank", "DEFAULT");
        loaded.skin = c.getString(path + ".skin", "normal");
        loaded.previousSkin = c.getString(path + ".previous-skin", "normal");
        loaded.name = c.getString(path + ".name", real);
        loaded.previousName = c.getString(path + ".previous-name", "");
        loaded.candidate = c.getString(path + ".candidate", "");
        loaded.active = c.getBoolean(path + ".active", false);
        cache.put(uuid, loaded);
        return loaded;
    }

    public void handleQuit(Player player) {
        UUID uuid = player.getUniqueId();
        awaitingChatInput.remove(uuid);
        NickState st = cache.get(uuid);
        if (st != null && st.active) {
            disguise.reset(player, false, null);
        }
        disguise.clearCache(uuid);
        cache.remove(uuid);
    }

    public void restoreOnShutdown(Player player) {
        UUID uuid = player.getUniqueId();
        awaitingChatInput.remove(uuid);
        NickState st = cache.get(uuid);
        if (st != null && st.active) {
            disguise.reset(player, false, null);
            TabHook.reset(player, realName(player), plugin.getConfig().getStringList("tab-hidden-lines"));
        }
    }

    public void beginChatInput(Player player) {
        awaitingChatInput.add(player.getUniqueId());
    }

    public boolean consumeChatInput(Player player) {
        return player != null && awaitingChatInput.remove(player.getUniqueId());
    }

    public void cancelChatInput(Player player) {
        if (player != null) {
            awaitingChatInput.remove(player.getUniqueId());
        }
    }

    public NickProfile get(Player player) {
        NickState st = state(player);
        return new NickProfile(st.rank, st.skin, st.name);
    }

    public String realName(Player player) {
        NickState st = state(player);
        return st.realName != null ? st.realName : disguise.getRealName(player);
    }

    public String previousNick(Player player) {
        NickState st = state(player);
        String real = realName(player);
        if (st.previousName != null && !st.previousName.isEmpty() && !st.previousName.equalsIgnoreCase(real)) {
            return st.previousName;
        }
        if (st.name != null && !st.name.isEmpty() && !st.name.equalsIgnoreCase(real)) {
            return st.name;
        }
        return null;
    }

    /**
     * Validates a player-entered custom nickname. Returns null when valid, or a short error message when invalid.
     */
    public String validateCustomName(Player player, String raw) {
        if (raw == null) {
            return "You cannot enter an empty username.";
        }
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) {
            return "You cannot enter an empty username.";
        }
        if (trimmed.length() < 3 || trimmed.length() > 16) {
            return "Usernames must be 3 to 16 characters long.";
        }
        if (!VALID_USERNAME.matcher(trimmed).matches()) {
            return "Use only letters (A-Z), numbers (0-9), and underscores (_).";
        }

        List<String> blocked = plugin.getConfig().getStringList("blocked-custom-names");
        if (blocked != null) {
            for (String b : blocked) {
                if (b != null && b.trim().equalsIgnoreCase(trimmed)) {
                    return "That username is not allowed.";
                }
            }
        }

        UUID selfId = player.getUniqueId();
        for (Player other : Bukkit.getOnlinePlayers()) {
            if (other.getUniqueId().equals(selfId)) {
                continue;
            }
            if (realName(other).equalsIgnoreCase(trimmed) || shownName(other).equalsIgnoreCase(trimmed)) {
                return "That username is already used by an online player.";
            }
        }
        return null;
    }

    public void setCandidate(Player p, String customName) {
        NickState st = state(p);
        String clean = disguise.sanitizeNick(customName);
        st.candidate = clean;
        plugin.getConfig().set("players." + p.getUniqueId() + ".candidate", clean);
        plugin.saveConfig();
    }

    public boolean isOpCommandRealNameEnabled() {
        return plugin.getConfig().getBoolean("op-see-real-in-commands", true);
    }

    public boolean canSeeRealNames(CommandSender sender) {
        if (sender == null) {
            return false;
        }
        return sender.isOp() || sender.hasPermission("nickbook.see.real") || sender.hasPermission("nickbook.developer");
    }

    public boolean canUseAdminLookup(CommandSender sender) {
        if (sender == null) {
            return false;
        }
        return sender.isOp() || sender.hasPermission("nickbook.admin") || sender.hasPermission("nickbook.developer");
    }

    public String findRealNameByNick(String nick) {
        if (nick == null || nick.isEmpty()) {
            return null;
        }
        for (NickState st : cache.values()) {
            if (st.active && st.name != null && st.realName != null && st.name.equalsIgnoreCase(nick)) {
                return st.realName;
            }
        }
        return null;
    }

    public String findNickByRealName(String realName) {
        if (realName == null || realName.isEmpty()) {
            return null;
        }
        for (NickState st : cache.values()) {
            if (st.active && st.realName != null && st.name != null && st.realName.equalsIgnoreCase(realName)) {
                return st.name;
            }
        }
        return null;
    }

    public List<String> getOnlineRealNamesMatching(String prefix) {
        String lower = prefix == null ? "" : prefix.toLowerCase(Locale.ROOT);
        List<String> matches = new ArrayList<String>();
        for (NickState st : cache.values()) {
            if (st.active && st.realName != null && st.realName.toLowerCase(Locale.ROOT).startsWith(lower)) {
                matches.add(st.realName);
            }
        }
        return matches;
    }

    public boolean isKnownOnlineName(String candidate) {
        if (candidate == null || candidate.isEmpty()) {
            return false;
        }
        for (NickState st : cache.values()) {
            if (st.realName != null && st.realName.equalsIgnoreCase(candidate)) {
                return true;
            }
            if (st.active && st.name != null && st.name.equalsIgnoreCase(candidate)) {
                return true;
            }
        }
        return false;
    }

    public String rewriteCommandForOp(String rawCommand, boolean hasLeadingSlash) {
        if (!isOpCommandRealNameEnabled() || rawCommand == null || rawCommand.isEmpty()) {
            return rawCommand;
        }
        String body = hasLeadingSlash && rawCommand.startsWith("/") ? rawCommand.substring(1) : rawCommand;
        String[] parts = body.split(" ", -1);
        if (parts.length < 2) {
            return rawCommand;
        }

        String label = parts[0].toLowerCase(Locale.ROOT);
        int colon = label.indexOf(':');
        if (colon >= 0 && colon + 1 < label.length()) {
            label = label.substring(colon + 1);
        }

        if (getPassthroughCommands().contains(label)) {
            return rawCommand;
        }

        boolean firstArgOnly = getChatMessageCommands().contains(label);
        int limit = firstArgOnly ? Math.min(2, parts.length) : parts.length;
        boolean changed = false;

        for (int i = 1; i < limit; i++) {
            String token = parts[i];
            if (token.isEmpty()) {
                continue;
            }
            String nick = findNickByRealName(token);
            if (nick != null && !nick.equalsIgnoreCase(token)) {
                parts[i] = nick;
                changed = true;
            }
        }

        if (!changed) {
            return rawCommand;
        }

        StringBuilder rebuilt = new StringBuilder(rawCommand.length() + 16);
        if (hasLeadingSlash) {
            rebuilt.append('/');
        }
        for (int i = 0; i < parts.length; i++) {
            if (i > 0) {
                rebuilt.append(' ');
            }
            rebuilt.append(parts[i]);
        }
        return rebuilt.toString();
    }

    private Set<String> getPassthroughCommands() {
        List<String> list = plugin.getConfig().getStringList("real-name-passthrough-commands");
        if (list == null || list.isEmpty()) {
            list = DEFAULT_PASSTHROUGH;
        }
        Set<String> set = new HashSet<String>();
        for (String item : list) {
            if (item != null) {
                set.add(item.trim().toLowerCase(Locale.ROOT));
            }
        }
        return set;
    }

    private Set<String> getChatMessageCommands() {
        List<String> list = plugin.getConfig().getStringList("chat-message-commands");
        if (list == null || list.isEmpty()) {
            list = DEFAULT_CHAT_COMMANDS;
        }
        Set<String> set = new HashSet<String>();
        for (String item : list) {
            if (item != null) {
                set.add(item.trim().toLowerCase(Locale.ROOT));
            }
        }
        return set;
    }

    public String findRankKey(String input) {
        if (input == null) {
            return null;
        }
        for (String key : ranks()) {
            if (key.equalsIgnoreCase(input)) {
                return key;
            }
        }
        return null;
    }

    public boolean setRank(Player p, String rankInput) {
        String key = findRankKey(rankInput);
        if (key == null || !plugin.getConfig().isString("ranks." + key)) {
            return false;
        }
        NickState st = state(p);
        st.rank = key;
        plugin.getConfig().set("players." + p.getUniqueId() + ".rank", key);
        plugin.saveConfig();
        if (st.active) {
            applyVisuals(p);
        }
        return true;
    }

    public String setSkin(Player p, String skinInput) {
        NickState st = state(p);
        String chosen = skinInput == null ? "normal" : skinInput.toLowerCase(Locale.ROOT);
        if ("previous".equals(chosen)) {
            chosen = (st.previousSkin != null && !st.previousSkin.isEmpty()) ? st.previousSkin : "normal";
        } else {
            st.previousSkin = st.skin;
            plugin.getConfig().set("players." + p.getUniqueId() + ".previous-skin", st.previousSkin);
        }
        st.skin = chosen;
        plugin.getConfig().set("players." + p.getUniqueId() + ".skin", chosen);
        plugin.saveConfig();
        if (st.active) {
            applyVisuals(p);
        }
        return chosen;
    }

    public String randomName(Player p) {
        List<String> names = new ArrayList<String>(plugin.getConfig().getStringList("random-names"));
        if (names.isEmpty()) {
            names.add("PixelPilot");
        }
        NickState st = state(p);
        String currentName = st.name;
        String currentCandidate = st.candidate;

        List<String> pool = new ArrayList<String>(names);
        if (pool.size() > 1) {
            pool.removeIf(n -> n.equalsIgnoreCase(currentCandidate));
        }
        if (pool.size() > 1) {
            pool.removeIf(n -> n.equalsIgnoreCase(currentName));
        }
        if (pool.isEmpty()) {
            pool = names;
        }

        String value = disguise.sanitizeNick(pool.get(ThreadLocalRandom.current().nextInt(pool.size())));
        st.candidate = value;
        plugin.getConfig().set("players." + p.getUniqueId() + ".candidate", value);
        plugin.saveConfig();
        return value;
    }

    public String candidate(Player p) {
        NickState st = state(p);
        if (st.candidate == null || st.candidate.trim().isEmpty()) {
            return randomName(p);
        }
        return st.candidate;
    }

    public void useCandidate(Player p) {
        NickState st = state(p);
        String chosen = disguise.sanitizeNick(candidate(p));
        if (st.name != null && !st.name.equalsIgnoreCase(chosen) && !st.name.equalsIgnoreCase(realName(p))) {
            st.previousName = st.name;
            plugin.getConfig().set("players." + p.getUniqueId() + ".previous-name", st.previousName);
        }
        st.name = chosen;
        plugin.getConfig().set("players." + p.getUniqueId() + ".name", chosen);
        applySilently(p);
    }

    public void reset(Player p) {
        awaitingChatInput.remove(p.getUniqueId());
        NickState st = state(p);
        if (st.active && st.name != null && !st.name.equalsIgnoreCase(realName(p))) {
            st.previousName = st.name;
            plugin.getConfig().set("players." + p.getUniqueId() + ".previous-name", st.previousName);
        }
        st.active = false;
        plugin.getConfig().set("players." + p.getUniqueId() + ".active", false);
        plugin.saveConfig();

        String real = realName(p);
        disguise.reset(p, true, () -> {
            if (!p.isOnline()) {
                return;
            }
            p.setDisplayName(real);
            p.setPlayerListName(null);
            TabHook.reset(p, real, plugin.getConfig().getStringList("tab-hidden-lines"));
            ActionBar.clear(p);
        });
        p.setDisplayName(real);
        p.setPlayerListName(null);
        TabHook.reset(p, real, plugin.getConfig().getStringList("tab-hidden-lines"));
        ActionBar.clear(p);
        p.sendMessage(color("&aNickname reset."));
    }

    public List<String> ranks() {
        ConfigurationSection section = plugin.getConfig().getConfigurationSection("ranks");
        if (section == null) {
            return Collections.emptyList();
        }
        return new ArrayList<String>(section.getKeys(false));
    }

    public void applySilently(Player p) {
        NickState st = state(p);
        st.active = true;
        plugin.getConfig().set("players." + p.getUniqueId() + ".active", true);
        plugin.saveConfig();
        applyVisuals(p);
    }

    public void applyVisuals(Player p) {
        NickState st = state(p);
        String nick = disguise.sanitizeNick(st.name);
        st.name = nick;

        disguise.apply(p, nick, st.skin, () -> {
            if (!p.isOnline() || !isNicked(p)) {
                return;
            }
            applyBukkitNames(p);
            applyTab(p);
            ActionBar.sendNicked(p);
        });

        applyBukkitNames(p);
        applyTab(p);
        ActionBar.sendNicked(p);
    }

    private void applyBukkitNames(Player p) {
        String shown = formattedName(p);
        p.setDisplayName(shown);

        // 1.8.8 tab list display names use full chat components (no 16-char limit).
        try {
            p.setPlayerListName(shown);
        } catch (IllegalArgumentException ex) {
            String list = shown.length() > 16 ? shown.substring(0, 16) : shown;
            if (list.endsWith("\u00A7")) {
                list = list.substring(0, list.length() - 1);
            }
            p.setPlayerListName(list);
        }
    }

    public void applyTab(Player p) {
        if (isNicked(p)) {
            TabHook.apply(
                    p,
                    shownPrefix(p),
                    shownName(p),
                    plugin.getConfig().getBoolean("hide-nametag", false),
                    plugin.getConfig().getStringList("tab-hidden-lines")
            );
        } else {
            TabHook.reset(p, realName(p), plugin.getConfig().getStringList("tab-hidden-lines"));
        }
    }

    public String formattedName(Player p) {
        return shownPrefix(p) + shownName(p);
    }

    public String shownName(Player p) {
        return isNicked(p) ? get(p).name() : realName(p);
    }

    public String shownPrefix(Player p) {
        if (isNicked(p)) {
            return color(plugin.getConfig().getString("ranks." + get(p).rank(), "&7"));
        }
        return color(LuckPermsHook.prefix(p));
    }

    public String shownSuffix(Player p) {
        if (isNicked(p)) {
            return "";
        }
        return color(LuckPermsHook.suffix(p));
    }

    public boolean isNicked(Player p) {
        return state(p).active;
    }

    public String color(String text) {
        if (text == null) {
            return "";
        }
        return ChatColor.translateAlternateColorCodes('&', text);
    }
}
