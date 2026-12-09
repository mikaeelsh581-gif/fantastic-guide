# NickBook (Spigot 1.8.8 / 1.8.9)

Hypixel-style `/nick` written-book setup plugin for your own Spigot 1.8.8 server (Java 17 runtime, Java 8 bytecode target).

> Note: This plugin only works on servers you control. It cannot change nicknames on the real Hypixel network.

## Features
- Packet-based virtual book setup flow with Hypixel-style colors and bold/underlined formatting (never overwrites player inventory slots).
- Steps: Rank -> Skin -> Name (Custom Username or Random Name) -> Confirm / Reroll -> Final Confirmation.
- Custom Username Book GUI (`/nick custom`) with Hypixel-style virtual Sign Editor input, private Chat input, and direct `/nick name <customName>` support.
- Admin and Developer lookup command (`/realname <nick>`, `/realname list`, `/nick check <nick>`, `/nick list`) with `nickbook.admin` and `nickbook.developer` permissions.
- True 1.8.8 NMS `GameProfile` disguise: hides your real username above your head, in tab, and in player packets, and swaps your skin.
- OP-only real username visibility in command tab-completion and command targeting (`nickbook.see.real`, default `op`).
- Action bar while nicked: `&fYou are currently &cNICKED`.
- Automatic TAB API hook (tablist, nametag, profile sync, subtitle clearing, join/reload sync).
- PlaceholderAPI expansion (`%nickbook_name%`, `%nickbook_prefix%`, `%nickbook_suffix%`, `%nickbook_displayname%`, `%nickbook_realname%`, `%nickbook_is_nicked%`).
- LuckPerms real prefix/suffix support via reflection (no compile dependency).
- Safe with LPC (does not override chat when LPC is installed; includes fallback chat formatting when LPC is absent).

## Commands
- `/nick` - Open setup book (Rank step)
- `/nick custom` - Open custom username book GUI
- `/nick reset` - Reset nickname, real username, skin, and TAB lines
- `/nick rank <rank>` - Choose rank and open Skin step
- `/nick skin <normal|alex|steve|random|previous>` - Choose skin and open Name step
- `/nick name random` - Generate a random candidate and open Reroll screen
- `/nick name sign` or `/nick name custom` - Open Hypixel-style Sign input for a custom username
- `/nick name chat` - Enter a custom username privately via chat
- `/nick name <customName>` - Preview and confirm a custom username directly
- `/nick name reuse` - Reuse your previous nickname
- `/nick name previous` or `/nick _use` - Apply the candidate name and open Confirmation
- `/realname <nick>` (aliases: `/rn`, `/nickcheck`, `/checknick`, `/nicklist`, or `/nick check <nick>`) - Show the real username of a nicked player (requires `nickbook.admin` or `nickbook.developer`)
- `/realname` or `/realname list` (or `/nick list`) - List all currently online nicked players with their real usernames

## Permissions
- `nickbook.use` (default: `true`) - Use `/nick`
- `nickbook.custom` (default: `true`) - Enter a custom nickname
- `nickbook.see.real` (default: `op`) - See and target real usernames in command tab-complete
- `nickbook.admin` (default: `op`) - Use `/realname`, `/nick check`, and `/nick list`
- `nickbook.developer` (default: `op`) - Developer permission granting `nickbook.admin` and `nickbook.see.real`

## Build
GitHub Actions builds `target/nickbook-1.5.0.jar` using Temurin JDK 17 with Java 8 bytecode target.
