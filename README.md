# Los Pitufos

Client-side Fabric mod for Minecraft 26.2 (Java 25).

## Install

1. Install [Fabric Loader](https://fabricmc.net/use/) 0.18 or newer for Minecraft 26.2, and Java 25.
2. Put [Fabric API](https://modrinth.com/mod/fabric-api) for 26.2 and `los-pitufos-<version>.jar` into `.minecraft/mods`.
3. Start the game and press **Right Shift** to open the menu.

Build it yourself with `./gradlew build` (the JAR lands in `build/libs`), or start a test client with `./gradlew runClient`.

There is also a build for Minecraft 1.21.11 (Java 21, Fabric API for 1.21.11): `./gradlew -p mc-1.21.11 build` writes `los-pitufos-<version>+mc1.21.11.jar` to `mc-1.21.11/build/libs`.
`cargo` is optional: without it the mod uses its Java paths instead of the Rust library.

## Module editor

Open the menu and type: the search is ready and lists the modules with those words in their name, from every category. If no name matches, it looks at game mode, category and description. **Ctrl+F** goes back to the search.
**Enter** opens the first result. Clear the search with **×** or **Esc** to see the selected module's category.

- Click a module to edit it. Use its switch or right-click its name to toggle it. The editor stays open at the same width.
- Click a mode such as **Bind Mode** to open its dropdown. Click an option or use **↑** and **↓** followed by **Enter**. Click outside or press **Esc** to cancel.
- Use the tabs above the controls to switch sections. Drag the Player ESP model to rotate it. In Disguise, click the preview name, face or cape to edit that part.
- Click a field to place the cursor, drag to select or double-click to select all. The usual clipboard shortcuts work. **Tab** and **Shift+Tab** move between visible fields.
- Click the number above a slider for an exact value. Use a decimal point or comma, or type a range like `20-40`. **Enter** applies valid edits and **Esc** cancels a draft.
- Click a hex code to type a color or its swatch for the color editor. Use `#RRGGBB` to keep opacity or `#RRGGBBAA` to change it. **Back** returns to the same section.
- Click the gear and then **Confirm** to restore the current module, color or interface settings.
- **Settings → Switch to Pitufos v2** changes the menu to a flower with one petal per category. Click a petal for its modules, or your head in the middle for the settings; in the list, a click switches a module and a right click opens its settings. The flower turns clockwise and stops while the mouse is on a petal; Reduce Motion keeps it still. Esc or a click outside goes one step back. **Switch to classic menu**, in the same place, goes back. Modules, keys and configs are the same in both, and loading or resetting a config keeps the menu you chose. White, the default **Accent Color**, shows as pink in v2; any other color tints the whole flower.
- **Settings → Reduce Motion** removes the opening zoom, transitions and blinking caret, and freezes background effects. Menu blur follows Minecraft's own setting. **Fog** and **Particles** can be switched off independently.
- **Settings → Click Sound** sets the volume of the on/off switches in the menu; 0 is silent. A resource pack with `assets/pitufosclient/sounds/click.ogg` replaces the sound.

## Keybinds

| Action | Default |
|---|---|
| Open the menu | Right Shift (also in Options > Controls) |
| All modules, including `Toggle Sprint / Force Toggle` | Unbound |

**Keybinds**, below Settings in the menu, lists every module with its key; click a row to change it. You can also click a module in the menu, click its `Toggle Bind` row on the right and press a key or a mouse button (middle, 4, 5...).
Escape, Delete, Backspace or a right click clears it. Enter keeps the old key. Existing profiles keep their saved keys.

## Friends

Aim at a player and press **Shift + middle click** to add them. You can also type or paste a name in **Friends** and press Enter.
The same shortcut on a friend removes them, and so does the **x** beside a name. Your own account and duplicate names are excluded.

- **Nickname**: click a name in the list. It replaces the real name in chat, tab, the scoreboard, nametags and Player ESP, only on your screen.
- **The switch beside a name** makes one friend count as any other player, for a duel. **Use Friends** does that for all of them.

Combat modules skip friends and pause automated explosions near them. Player ESP draws them in **Friend Color** (or hides them with **Friends** off), and Base Finder ignores them.
Manual attacks still work. The client can only check players loaded in your world.

## Combat techniques

Use these only on worlds and servers that allow them. None of them promises a hit or a kill. "Bind" modules act once per key press, the others react to what you do.

Every category is split into sections; in Combat each one is a game mode. Crystal holds Auto Hit Crystal, Safe Anchor, Anchor Macro and Over Totem; Auto Mace is in Spear x Mace: it swaps and smashes in one tick, after an axe hit on a raised shield (`Auto Hit` Off only pulls out the mace). Auto Shield Breaker is in UHC and also takes an axe from your inventory. The others:

| Module | Mode | Start | What it does | Limits |
| --- | --- | --- | --- | --- |
| Insta Cart | Cart | shot with a Flame bow | rail, then TNT minecart in front of the arrow | needs a short draw: a full draw leaves your reach before the cart exists. `Turn Shot` turns the shot to a spot in reach when you aim at a player above or below; three blocks above the floor, none is |
| Xbow Cart | Cart | bind | rail, fire and TNT minecart next to the player closest to your crosshair, then the shot, one per tick | needs a loaded crossbow, flint and steel and floor for cart and fire in reach; the blast also hurts you |
| DTap | Spear x Mace | your charged spear hits while you fall | one mace hit | needs more than 1.5 blocks of fall |
| Lunge Swap | Spear x Mace | bind | swaps to a Lunge spear and jabs in the same tick, or as soon as the server takes it; press again to chain lunges | Minecraft allows no jab earlier than 250 ms before the full charge; the server decides the distance (Lunge level); no lunge in water, riding, gliding or hungry |
| Pearl Grappling | Spear x Mace | bind | throws a pearl at the player closest to your crosshair within `FOV`, optional mace hit | you arrive beside the player; it can miss a player who was launched or changed direction less than 0.35 s ago |
| Pearl Catch | Spear x Mace | bind | throws a pearl up and a wind charge into it: you arrive about 20 blocks up, or 13 with `Wind Charge Delay` at 0; `Angle` adds distance | needs open sky; Minecraft's random spread makes some charges miss, more of them the higher you go |
| Anti Fall Damage | Spear x Mace | a fall of `Min Fall Distance` or more | throws a wind charge under you just before you land, so the fall does no damage | needs wind charges in the hotbar; waits while you have a mace and an enemy within `Mace Range` |
| Mace Prediction | Spear x Mace | an enemy in the air with a mace | draws the flight, the landing and what a hit reaches from there, in `Danger Color` when that is you | not for gliding players; knows only what the server sent so far |
| Quick Throw | Spear x Mace | one key per item | throws a pearl, wind charge or splash potion where you look and goes back to your slot | |
| Auto Cobweb | UHC | bind | one try to put a cobweb at the feet of the player you look at, or up to 1 block below | says so when no spot is reachable |
| Auto Drain | UHC | your crosshair on a water or lava source | scoops it with an empty bucket from the hotbar and goes back to your slot; `Keep Own` leaves what you poured | you aim; flowing water cannot be scooped |
| Instant Crossbow | UHC | bind | takes a loaded crossbow in hand, from the hotbar or the inventory, and puts it back after the shot or on the next press | from the inventory only while you stand still, or with `While Moving` |
| Auto Pot | Nether Pot | your health at or below `Health` | throws one splash potion of healing at your feet and goes back to your slot; the next one only after that one landed | hotbar potions only |
| Mace Pot | Nether Pot | a mace in your hotbar and no strength or speed | throws the splash potions at your feet, from the hotbar or the inventory | from the inventory only while you stand still, or with `While Moving` |
| Auto Pot Refill | Nether Pot | your open inventory | fills empty hotbar slots with splash potions, one per tick | |
| Jump Reset | Sword | a hit knocks you back | jumps in the same tick; Training only measures your timing | helps while you run at the attacker, not while standing |
| Kb Displacement | Sword | charged sprint hit | sends the sprint knockback to one side, or towards you at 180° | your hit lands one tick later; above 60° you step that way for that tick |
| WTap | Sword | sprint hit on a player | lets go of W for `Hold Length` | |
| STap | Sword | hit on a player | presses S for `Hold Length` | |
| Aim Assist | Sword | your mouse moves near a player | helps the camera onto the player at `Speed` or slower, and stops there | does nothing while the mouse is still; the turn itself can be detected |
| Hit Select | Sword | your click on a player | drops clicks that would deal no damage, or that come on the way up of a jump | |
| Triggerbot | Sword | a player under your crosshair | hits once your attack has a random charge in `Attack Charge` (80 to 100%); 0 hits at once but weakly; breaks shields with Auto Shield Breaker on | you aim; not with a spear |
| Silent Aura | Sword | a player in `Aim Range` and `FOV` | turns without moving your camera and hits | hits only in Minecraft's own reach; the turn itself can be detected |
| Hit Swap | Spear x Mace | your click on a player | hits with an axe on a shield, a Density mace in a fall, else a Breach mace | the server decides the damage of a swapped hit |
| Double Hand | Crystal | a crystal, a charged anchor, a falling mace or a hit near you would kill | holds a hotbar totem in your main hand until the danger is over | cannot know an enemy's strength potion; hits count only while your offhand has no totem |
| Totem Predict | Crystal | as Double Hand, and a deadly fall | puts a totem from your inventory in hotbar slot 9 and holds it while something would kill you | fills slot 9 only while you stand still, or with `While Moving`; one kill it cannot see coming still kills |
| Anti Misclick | Crystal | your right click | drops clicks that open an ender chest, put glowstone on the ground or charge an anchor twice | |

**Bind Mode** in Safe Anchor, Triggerbot, Silent Aura, Aim Assist, Freecam and Free Look chooses between switching the module with its key and running it only while you hold the key.

- **Over Totem → Hotbar Refill** (off) moves a totem from the hotbar to the offhand whenever the offhand is empty. It costs your attack charge, as the F key does.
- **Anti Suicide** in Anchor Macro and Auto Hit Crystal (on) skips an explosion that would kill you. A totem in your offhand counts as safe.
- **Wait For Crits** in Triggerbot and Silent Aura lets go of W for a tick in the air, because Minecraft gives no crit to a sprinting player.
- Auto Mace, DTap, Lunge Swap and Pearl Grappling use the mace with the most Density. With an axe in the hotbar they break a raised shield first and smash in the next tick; a very fast fall may leave no time for both.

Times are in milliseconds. The game acts once per tick (50 ms), so they round up to the next 50. Safe Anchor ignores anchors a layer or more above your feet.

## Quality-of-life modules

| Module | Where | What it does |
|---|---|---|
| Toggle Sprint | Movement / Ground | Auto sprints when you move forward. Toggle uses the sprint key or Force Toggle. Vanilla leaves control to the game. |
| Disguise | Visual / Appearance | Edit your local name (tab, chat and scoreboard), skin and arms under Profile. Preview capes under Capes and choose Original to restore your own. |
| Streamer Mode | Misc | Hides your name, coordinates, the server address and held item names on your screen. Nothing sent to the server changes. |
| Module List | Visual / Screen | Your active modules in a corner of the screen, with their mode. |
| Command Macro | Misc | Up to five keys, each sending its own command (`/home`) or chat message once per press. |
| Item Highlight | Visual | Marks items below 15% durability in the hotbar and in every slot. |
| Trajectories | Visual | Path and landing spot of the arrow, trident, pearl, potion or wind charge in your hand, and of pearls already in the air (**Pearls In Flight**). All three arrows of Multishot. No water drag. |
| Player ESP | Visual / ESP | **Totem Pops**: the `-2` behind a name means two totems lost since that player last died. Counts only while the module is on. |
| Storage ESP | Visual / ESP | **Machines** (off) also marks furnaces, dispensers, droppers, crafters and brewing stands. |
| Item ESP | Visual / ESP | Also the Block ESP: pick any block under **Items**, each with its own color, and it shows through walls. |
| Freecam | Visual / World | **Stop When Hit** (on) returns to your body on any damage, also from hunger or poison. |
| Free Look | Visual / World | Hold its key to look around while your player keeps facing, walking and hitting the old way. **Third Person** (on) shows you from behind. |
| View Model | Visual / Appearance | Position, angle and size of the items in your hands. **Swing Speed** changes only the swing you see. |
| Durability Numbers | Visual | `Durability: 1234 / 1561 (79%)` in tooltips. |
| No Blindness / No Nausea | Visual | Removes the screen effects. The potion effect itself stays. |

### Streamer Mode limits

It hides text it can recognise: your name, IPv4 addresses, the address of the server you are on, and `x y z` coordinates.
Images, maps, signs and other mods are not touched.

## Commands

They run in your client and are never sent to the server. A server command with the same name is hidden by them.
In `rename`, `setserver` and `settag`, a name with spaces needs quotes (`"My base"`).

| Command | |
|---|---|
| `/profile create <name>` | New profile from the current settings |
| `/profile load <name>` | Switches to a profile |
| `/profile save` | Saves the current one |
| `/profile list` | Lists profiles, tags and servers |
| `/profile delete <name>` | Deletes one; `Default` always stays |
| `/profile rename <old> <new>` | Renames one |
| `/profile setserver <profile> <address>` | Loads it by itself on that server |
| `/profile settag <profile> <tag>` | Survival, PvP, Minigames, Streaming or Creative |

A profile (config) holds module settings and keybinds. In the menu, open **Configs**, type a name and press **Save config**: one for crystal,
one for sword. Click a config to load it, press `x` twice to delete it. Without a name, **Save config** saves the active one.
**Reset config** turns every module off and puts every setting and key back to default; your friends and saved configs stay.

A config you named changes only when you save it. What you change in between is kept for the next start and, if a server picked the config, for
your next visit. It is gone when another named config takes over, or when you load any config yourself. `Default` saves every change on its own, so a reset while it is active empties it.

When you join a server, the profile with its exact address wins, then the longest address contained in it. Without a match, the one you
chose stays; if you chose none it is `Default`. A profile tagged `Streaming` turns Streamer Mode on.

## Files

Everything is in `.minecraft/config/pitufosclient/`:

| File | |
|---|---|
| `profiles.json` | Active profile, server addresses, tags and friends |
| `live.json` | What was in use last in a profile other than `Default`, with the changes you did not save |
| `profiles/<name>.json` | One file per profile. Copy it to share it; files dropped in here show up in the list. |

A broken file is renamed to `.corrupt` and the defaults are used. A file the disk refuses to open, for example because a backup tool holds it, stays as it is and is not saved over.
A module that has an error is switched off with a message, and the game goes on. The old `config/pitufosclient.json` is imported into
`Default` on the first start and left where it is.

## Manual test checklist

- [ ] In Auto, walk forward and check sprint starts. In Toggle, tap sprint, stop, then walk again. Tap again while moving to stop sprinting.
- [ ] Item Highlight: `/give @s diamond_pickaxe[damage=1400]` has a red border in the hotbar and inventory.
- [ ] Durability Numbers: `/give @s diamond_sword[damage=327]` shows `1234 / 1561 (79%)` once, also with F3+H.
- [ ] No Blindness / No Nausea: `/effect give @s blindness` and `nausea`: clear view, effect icons still there.
- [ ] Profiles: `/profile create A`, `/profile setserver A <address>`, join that server: A is active. Leave: `Default`.
- [ ] Streamer Mode: check TAB, F3, your name tag (F5), chat and scoreboard. Turn it off: all text is back, old chat too.
- [ ] Keybinds: open a module, bind it to a key, to mouse button 4, then clear it with a right click.
