package com.mikaeel.nickbook.ui;

import com.mikaeel.nickbook.NickBookPlugin;
import com.mikaeel.nickbook.service.NickService;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class NickBook {
    // Arrow U+27A4
    private static final String ARROW = "\u27A4 ";

    private NickBook() {}

    public static void openRank(NickBookPlugin p, Player player, NickService s) {
        open(player, Collections.singletonList(LegacyBook.compose(
                LegacyBook.text("Let's get you set up with your nickname! First, you'll need to choose which ", "black", false, false),
                LegacyBook.text("RANK", "black", true, false),
                LegacyBook.text(" you would like to be shown as when nicked.\n\n", "black", false, false),
                LegacyBook.richOption("/nick rank DEFAULT", "Click here to be shown as DEFAULT",
                        LegacyBook.text(ARROW, "black", false, false),
                        LegacyBook.text("DEFAULT\n", "gray", false, false)),
                LegacyBook.richOption("/nick rank VIP", "Click here to be shown as VIP",
                        LegacyBook.text(ARROW, "black", false, false),
                        LegacyBook.text("VIP\n", "green", false, false)),
                LegacyBook.richOption("/nick rank VIP+", "Click here to be shown as VIP+",
                        LegacyBook.text(ARROW, "black", false, false),
                        LegacyBook.text("VIP", "green", false, false),
                        LegacyBook.text("+\n", "gold", false, false)),
                LegacyBook.richOption("/nick rank MVP", "Click here to be shown as MVP",
                        LegacyBook.text(ARROW, "black", false, false),
                        LegacyBook.text("MVP\n", "aqua", false, false)),
                LegacyBook.richOption("/nick rank MVP+", "Click here to be shown as MVP+",
                        LegacyBook.text(ARROW, "black", false, false),
                        LegacyBook.text("MVP", "aqua", false, false),
                        LegacyBook.text("+", "red", false, false))
        )));
    }

    public static void openSkin(NickBookPlugin p, Player player, NickService s) {
        open(player, Collections.singletonList(LegacyBook.compose(
                LegacyBook.text("Awesome! Now, which ", "black", false, false),
                LegacyBook.text("SKIN", "black", true, false),
                LegacyBook.text(" would you like to have while nicked?\n\n", "black", false, false),
                LegacyBook.richOption("/nick skin normal", "Click here to use your normal skin",
                        LegacyBook.text(ARROW, "black", false, false),
                        LegacyBook.text("My normal skin\n", "black", false, false)),
                LegacyBook.richOption("/nick skin alex", "Click here to use a Steve/Alex skin",
                        LegacyBook.text(ARROW, "black", false, false),
                        LegacyBook.text("Steve/Alex skin\n", "black", false, false)),
                LegacyBook.richOption("/nick skin random", "Click here to use a random skin",
                        LegacyBook.text(ARROW, "black", false, false),
                        LegacyBook.text("Random skin", "black", false, false))
        )));
    }

    public static void openName(NickBookPlugin p, Player player, NickService s) {
        List<String> parts = new ArrayList<String>();
        parts.add(LegacyBook.text("Alright, now you'll need to choose the ", "black", false, false));
        parts.add(LegacyBook.text("NAME", "black", true, false));
        parts.add(LegacyBook.text(" to use!\n\n", "black", false, false));

        if (player.hasPermission("nickbook.custom")) {
            parts.add(LegacyBook.richOption("/nick custom", "Click here to enter a custom username.",
                    LegacyBook.text(ARROW, "black", false, false),
                    LegacyBook.text("Enter a name\n", "black", false, false)));
        }

        parts.add(LegacyBook.richOption("/nick name random", "Click here to use a randomly generated name.",
                LegacyBook.text(ARROW, "black", false, false),
                LegacyBook.text("Use a random name\n", "black", false, false)));

        String prev = s.previousNick(player);
        if (prev != null && !prev.isEmpty()) {
            parts.add(LegacyBook.richOption("/nick name reuse", "Click here to reuse " + prev + ".",
                    LegacyBook.text(ARROW, "black", false, false),
                    LegacyBook.text("Reuse '", "black", false, false),
                    LegacyBook.text(prev, "dark_aqua", false, false),
                    LegacyBook.text("'\n", "black", false, false)));
        }

        parts.add(LegacyBook.text("\nTo go back to being your usual self, type:\n", "black", false, false));
        parts.add(LegacyBook.styledOption("/nick reset", "/nick reset", "Click here to reset your nickname.", "dark_red", true, false));

        open(player, Collections.singletonList(LegacyBook.compose(parts.toArray(new String[parts.size()]))));
    }

    public static void openCustomName(NickBookPlugin p, Player player, NickService s) {
        open(player, Collections.singletonList(LegacyBook.compose(
                LegacyBook.text("Choose how you want to set your custom ", "black", false, false),
                LegacyBook.text("USERNAME", "black", true, false),
                LegacyBook.text("!\n\n", "black", false, false),
                LegacyBook.richOption("/nick name sign", "Click here to type your custom name in a Sign GUI.",
                        LegacyBook.text(ARROW, "black", false, false),
                        LegacyBook.text("Enter a name\n", "dark_aqua", true, false)),
                LegacyBook.richOption("/nick name chat", "Click here to type your custom name privately in chat.",
                        LegacyBook.text(ARROW, "black", false, false),
                        LegacyBook.text("Type in chat\n", "dark_green", true, false)),
                LegacyBook.richOption("/nick name random", "Click here to use a randomly generated name.",
                        LegacyBook.text(ARROW, "black", false, false),
                        LegacyBook.text("Use a random name\n", "black", false, false)),
                LegacyBook.text("\nRules: 3-16 chars\n(A-Z, 0-9, _)\n\n", "dark_gray", false, false),
                LegacyBook.richOption("/nick name", "Click here to go back.",
                        LegacyBook.text(ARROW, "black", false, false),
                        LegacyBook.text("Go Back", "red", false, false))
        )));
    }

    public static void openRandomName(NickBookPlugin p, Player player, NickService s) {
        String candidate = s.randomName(player);
        List<String> parts = new ArrayList<String>();
        parts.add(LegacyBook.text("We've generated a random username for you:\n", "black", false, false));
        parts.add(LegacyBook.text(candidate + "\n\n", "black", true, false));
        parts.add(LegacyBook.styledOption("USE NAME\n", "/nick _use", "Click here to use this name.", "dark_green", true, true));
        parts.add(LegacyBook.styledOption("TRY AGAIN\n", "/nick name random", "Click here to generate another name.", "red", true, true));
        if (player.hasPermission("nickbook.custom")) {
            parts.add(LegacyBook.text("\nOr ", "dark_gray", false, false));
            parts.add(LegacyBook.styledOption("enter your own", "/nick custom", "Click here to enter a custom username.", "dark_aqua", false, true));
        }
        open(player, Collections.singletonList(LegacyBook.compose(parts.toArray(new String[parts.size()]))));
    }

    public static void openCustomConfirm(NickBookPlugin p, Player player, NickService s, String customName) {
        open(player, Collections.singletonList(LegacyBook.compose(
                LegacyBook.text("You entered the custom username:\n", "black", false, false),
                LegacyBook.text(customName + "\n\n", "black", true, false),
                LegacyBook.styledOption("USE NAME\n", "/nick _use", "Click here to use this custom name.", "dark_green", true, true),
                LegacyBook.styledOption("TRY AGAIN\n", "/nick name sign", "Click here to type a different username.", "red", true, true),
                LegacyBook.text("\n", "black", false, false),
                LegacyBook.richOption("/nick name chat", "Click here to type your custom name in chat instead.",
                        LegacyBook.text(ARROW, "black", false, false),
                        LegacyBook.text("Type in chat instead", "dark_gray", false, true))
        )));
    }

    public static void openInvalidName(NickBookPlugin p, Player player, NickService s, String reason) {
        open(player, Collections.singletonList(LegacyBook.compose(
                LegacyBook.text("Invalid username!\n\n", "dark_red", true, false),
                LegacyBook.text(reason + "\n\n", "black", false, false),
                LegacyBook.styledOption("TRY AGAIN\n", "/nick name sign", "Click here to enter another custom name.", "dark_green", true, true),
                LegacyBook.styledOption("TYPE IN CHAT\n", "/nick name chat", "Click here to type your custom name in chat.", "dark_aqua", true, true),
                LegacyBook.styledOption("USE RANDOM", "/nick name random", "Click here to generate a random name.", "gold", true, true)
        )));
    }

    public static void openConfirmation(NickBookPlugin p, Player player, NickService s) {
        open(player, Collections.singletonList(LegacyBook.compose(
                LegacyBook.text("You have finished setting up your nickname!\n\nWhen you go into a game, you will be nicked as ", "black", false, false),
                LegacyBook.text(s.get(player).name(), "black", true, false),
                LegacyBook.text(".\n\nYou will not be nicked in lobbies.\n\nTo go back to being your usual self, type:\n", "black", false, false),
                LegacyBook.styledOption("/nick reset", "/nick reset", "Click here to reset your nickname.", "dark_red", true, false)
        )));
    }

    private static void open(Player player, List<String> pages) {
        if (!player.isOnline()) {
            return;
        }
        LegacyBook.open(player, pages);
    }
}
