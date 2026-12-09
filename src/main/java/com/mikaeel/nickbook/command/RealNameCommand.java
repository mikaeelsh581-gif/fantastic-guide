package com.mikaeel.nickbook.command;

import com.mikaeel.nickbook.model.NickProfile;
import com.mikaeel.nickbook.service.NickService;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.util.StringUtil;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Admin and Developer command to reveal the real username of nicked players.
 * Permissions: nickbook.admin or nickbook.developer (both default to op).
 */
public final class RealNameCommand implements TabExecutor {
    private static final String PREFIX = "&8[&bNickBook&8] ";
    private final NickService service;

    public RealNameCommand(NickService service) {
        this.service = service;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!service.canUseAdminLookup(sender)) {
            sender.sendMessage(service.color(PREFIX + "&cNo permission."));
            return true;
        }
        if (args.length == 0 || "list".equalsIgnoreCase(args[0])) {
            sendNickedList(sender);
            return true;
        }
        sendLookup(sender, args[0]);
        return true;
    }

    public void sendNickedList(CommandSender sender) {
        List<Player> nicked = new ArrayList<Player>();
        for (Player online : Bukkit.getOnlinePlayers()) {
            if (service.isNicked(online)) {
                nicked.add(online);
            }
        }
        if (nicked.isEmpty()) {
            sender.sendMessage(service.color(PREFIX + "&7No online players are currently nicked."));
            return;
        }
        sender.sendMessage(service.color(PREFIX + "&fOnline nicked players (&e" + nicked.size() + "&f):"));
        for (Player p : nicked) {
            NickProfile profile = service.get(p);
            String rankPrefix = service.shownPrefix(p);
            String real = service.realName(p);
            sender.sendMessage(service.color(" &7- ") + rankPrefix + profile.name()
                    + service.color(" &8-> &a" + real + " &8(&7Rank: &f" + profile.rank()
                    + "&7, Skin: &f" + profile.skin() + "&8)"));
        }
    }

    public void sendLookup(CommandSender sender, String query) {
        if (query == null || query.trim().isEmpty()) {
            sendNickedList(sender);
            return;
        }
        String trimmed = query.trim();

        // 1. Match active fake nickname first.
        for (Player online : Bukkit.getOnlinePlayers()) {
            if (service.isNicked(online)) {
                NickProfile profile = service.get(online);
                if (profile.name().equalsIgnoreCase(trimmed)) {
                    String real = service.realName(online);
                    sender.sendMessage(service.color(PREFIX + "&e" + profile.name()
                            + " &7is really &a" + real
                            + " &8(&7Rank: &f" + profile.rank()
                            + "&7, Skin: &f" + profile.skin() + "&8)"));
                    return;
                }
            }
        }

        // 2. Match real username (shows whether they are nicked or not).
        for (Player online : Bukkit.getOnlinePlayers()) {
            String real = service.realName(online);
            if (real.equalsIgnoreCase(trimmed)) {
                if (service.isNicked(online)) {
                    NickProfile profile = service.get(online);
                    sender.sendMessage(service.color(PREFIX + "&a" + real
                            + " &7is currently nicked as &e" + profile.name()
                            + " &8(&7Rank: &f" + profile.rank()
                            + "&7, Skin: &f" + profile.skin() + "&8)"));
                } else {
                    sender.sendMessage(service.color(PREFIX + "&a" + real + " &7is not currently nicked."));
                }
                return;
            }
        }

        sender.sendMessage(service.color(PREFIX + "&cNo online player found with nick or name '&f" + trimmed + "&c'."));
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (!service.canUseAdminLookup(sender)) {
            return Collections.emptyList();
        }
        if (args.length == 1) {
            return suggestTargets(args[0], true);
        }
        return Collections.emptyList();
    }

    public List<String> suggestTargets(String partial, boolean includeList) {
        Set<String> options = new LinkedHashSet<String>();
        if (includeList) {
            options.add("list");
        }
        for (Player online : Bukkit.getOnlinePlayers()) {
            if (service.isNicked(online)) {
                options.add(service.get(online).name());
            }
            options.add(service.realName(online));
        }
        List<String> matches = StringUtil.copyPartialMatches(partial == null ? "" : partial, options, new ArrayList<String>());
        Collections.sort(matches, String.CASE_INSENSITIVE_ORDER);
        return matches;
    }
}
