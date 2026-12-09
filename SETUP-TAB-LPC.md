# NickBook Setup Guide (LPC + TAB + PlaceholderAPI)

## 1. Install Plugins
- `NickBook` (`nickbook-1.5.0.jar`)
- `PlaceholderAPI` (required for LPC and TAB placeholders)
- `LuckPerms` (optional, for real rank prefix/suffix when not nicked)
- `LPC` (optional, for chat formatting)
- `TAB` (optional, hooked automatically in code via TAB API)

## 2. LPC Configuration
In `plugins/LPC/config.yml`, use NickBook placeholders in `chat-format`:

```yaml
chat-format: "%nickbook_prefix%%nickbook_name%%nickbook_suffix%&f: {message}"
```

When LPC is installed, NickBook automatically disables its fallback chat listener.

## 3. TAB Configuration (Usernames + Subtitles / Below-Name)
NickBook 1.5.0 automatically:
- Swaps your real NMS `GameProfile` username and skin so other players see your fake username above your head
- Tells TAB your new profile name (`setExpectedProfileName`) so TAB scoreboard teams keep working
- Sets tablist prefix/name and clears `tabsuffix` and `tagsuffix`
- Clears TAB UnlimitedNameTag extra subtitle lines (`belowname`, `abovename`, `subtitle` from `config.yml`)
- Re-applies on player join (`PlayerLoadEvent`) and `/tab reload` (`TabLoadEvent`)

### Hiding TAB's `belowname-objective` subtitle while nicked
If you use TAB's `belowname-objective` (a subtitle line shown under player nametags in `plugins/TAB/config.yml`), add a condition so TAB hides it for nicked players:

In `plugins/TAB/config.yml`:
```yaml
belowname-objective:
  enabled: true
  disable-condition: "%nickbook_is_nicked%=true"
```

Make sure `tablist-name-formatting.enabled: true` and `scoreboard-teams.enabled: true` are enabled in `plugins/TAB/config.yml`.

If you also want placeholder-based TAB groups in `plugins/TAB/groups.yml`:
```yaml
_DEFAULT_:
  tabprefix: "%nickbook_prefix%"
  customtabname: "%nickbook_name%"
  tabsuffix: "%nickbook_suffix%"
  tagprefix: "%nickbook_prefix%"
  tagsuffix: "%nickbook_suffix%"
```

## 4. Available Placeholders
- `%nickbook_name%` - Nickname if nicked, otherwise real username
- `%nickbook_prefix%` - Fake rank prefix if nicked, otherwise LuckPerms prefix
- `%nickbook_suffix%` - Empty if nicked, otherwise LuckPerms suffix
- `%nickbook_displayname%` - Prefix + name + suffix
- `%nickbook_realname%` - Always the real username (even while GameProfile is disguised)
- `%nickbook_is_nicked%` - `true` or `false`
