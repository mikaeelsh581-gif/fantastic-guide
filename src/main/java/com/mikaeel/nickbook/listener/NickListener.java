package com.mikaeel.nickbook.listener;

import com.mikaeel.nickbook.NickBookPlugin;
import com.mikaeel.nickbook.hook.CommandTabHook;
import com.mikaeel.nickbook.service.NickService;
import com.mikaeel.nickbook.ui.NickBook;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.server.ServerCommandEvent;

public final class NickListener implements Listener {
    private final NickBookPlugin plugin;
    private final NickService service;

    public NickListener(NickBookPlugin plugin, NickService service) {
        this.plugin = plugin;
        this.service = service;
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoin(PlayerJoinEvent e) {
        Player player = e.getPlayer();
        // Always capture the real username and original skin before any disguise runs.
        service.recordRealIdentity(player);
        CommandTabHook.inject(plugin, service, player);

        if (service.isNicked(player)) {
            // Delay 3 ticks so join packets finish before GameProfile swap + TAB sync.
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (player.isOnline() && service.isNicked(player)) {
                    service.applySilently(player);
                }
            }, 3L);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onQuit(PlayerQuitEvent e) {
        CommandTabHook.uninject(e.getPlayer());
        service.handleQuit(e.getPlayer());
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onPlayerCommand(PlayerCommandPreprocessEvent e) {
        if (!service.canSeeRealNames(e.getPlayer())) {
            return;
        }
        String rewritten = service.rewriteCommandForOp(e.getMessage(), true);
        if (!rewritten.equals(e.getMessage())) {
            e.setMessage(rewritten);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onServerCommand(ServerCommandEvent e) {
        String rewritten = service.rewriteCommandForOp(e.getCommand(), false);
        if (!rewritten.equals(e.getCommand())) {
            e.setCommand(rewritten);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onChatCustomInput(AsyncPlayerChatEvent e) {
        Player player = e.getPlayer();
        if (!service.consumeChatInput(player)) {
            return;
        }
        e.setCancelled(true);
        final String typed = e.getMessage() == null ? "" : e.getMessage().trim();
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (!player.isOnline()) {
                return;
            }
            if ("cancel".equalsIgnoreCase(typed)) {
                player.sendMessage(service.color("&cCustom nickname input cancelled."));
                NickBook.openCustomName(plugin, player, service);
                return;
            }
            String error = service.validateCustomName(player, typed);
            if (error != null) {
                player.sendMessage(service.color("&c" + error));
                NickBook.openInvalidName(plugin, player, service, error);
                return;
            }
            service.setCandidate(player, typed);
            NickBook.openCustomConfirm(plugin, player, service, typed);
        });
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onChat(AsyncPlayerChatEvent e) {
        if (Bukkit.getPluginManager().isPluginEnabled("LPC")) {
            return;
        }
        if (!plugin.getConfig().getBoolean("fallback-chat-format", true)) {
            return;
        }
        String prefix = service.shownPrefix(e.getPlayer()).replace("%", "%%");
        String name = service.shownName(e.getPlayer()).replace("%", "%%");
        String suffix = service.shownSuffix(e.getPlayer()).replace("%", "%%");
        e.setFormat(prefix + name + suffix + "\u00A7f: %2$s");
    }
}
