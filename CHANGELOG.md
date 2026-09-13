# Changelog

## Unreleased

### Editor
- **Wires are colored by branch.** The path from Entry starts white; wherever a node fans out, the
  first wire keeps the color it arrived with and every further wire starts the next of eight palette
  colors, inherited by its whole continuation — each branch becomes one thread the eye can follow.
  Deterministic (walked from Entry in wire-creation order, so only rewiring reshuffles), purely
  client-side (nothing in the dialog file; entry and boolean value wires keep their own colors), and
  a toggle in the editor settings next to the wire style — on by default.
- **The clipboard carries across dialogs**: copy or cut (new: Ctrl+X, also on the node right-click
  menu) nodes — groups included, with everything inside them — open another dialog and paste. Hand-
  picked node ids survive the trip when they're free in the target; clashes get freshened as before.
  Ctrl+V now pastes centred under the cursor (the empty-canvas right-click menu grows a Paste entry),
  while Ctrl+D still duplicates next to the original. Pins are dropped when pasting at root — they
  only mean something inside a group, where a pasted pin becomes a new port.

### Fixes
- **Re-clicking the conversation's NPC never restarts the dialog, and a click that lands "too soon"
  still counts.** The re-click-is-a-signal rule was gated on the session being parked in a Wait For —
  but the wait a click is meant for often arms a moment *after* the click, while the "come back and
  talk to me" line is still typing or pacing its `auto_continue`. Clicking in that window restarted the
  quest from the top. The gate is gone, and the click now stays pending until a wait passes (that's the
  `talked_again` it satisfied) or the next line is shown (a stale click must not insta-pass a later
  wait). No restart path is lost: a player who can click the NPC at all is in a non-blocking
  presentation.
- **`wait_for` no longer gives up on its own: `timeout_ticks` and `abandon_radius` both default to 0
  (off).** They used to default to 60 seconds and 64 blocks, so a "come back and talk to me"
  (`talked_again`) step silently closed its session the moment the player took longer than a minute or
  wandered too far — the timeout usually isn't wired, so the next click restarted the dialog from the
  top, looking like randomly lost progress. A quest step must survive however long the player takes;
  ending the conversation on time or distance is now something an author turns on deliberately. Files
  that set either field explicitly (the bundled tutorial does) behave exactly as before; files that
  relied on the old implicit values now wait forever.
- **Dialogs are sized to the window, not to the GUI scale.** A style's `placement.scale` now reads as
  "this big at GUI scale 2 on a 1080p window" and the panel keeps that fraction of the screen at any
  other GUI scale or resolution — it used to follow the GUI scale like the hotbar, ballooning over
  other mods' screens at scale 3+ and shrinking at 1. Applies to `screen`, `pinned` and
  `world_anchored` panels; `in_world` is sized in blocks and unchanged. GUI-scale changes and window
  resizes mid-line re-derive the size live.
- **Pinned dialogs no longer cover the pause menu** — nor anything reached from it: stepping into
  Settings used to bring the overlay back on top, because the options screens can't be told apart from
  a quest book by class. The first sight of the pause menu now latches until the player is back in the
  game with no screen open. Pinned lines still draw over gameplay screens (crafting table, quest book,
  inventory) so the instruction stays visible, but Esc means "step away from the game" — everything
  behind it dims the overlay like the rest of the HUD. (Needs VectorLib 0.2.2's screen-filtered
  `overScreens`.)
- `DamageTally` is class-loaded at init instead of first damage. It used to load lazily, and on a
  no-combat session the `SERVER_STOPPING` hook was its first touch — if the mod jar had been swapped
  under the running server by then, that read died with a `ZipException` in the shutdown log.
- Duplicate node ids in a dialog file are a parse error instead of silently keeping the last node.
- The NPC editor warns when a `config:` style is picked — those are client-side, so other players on a
  server would see the default style. The bundled `npcs_ld:tutorial_pickaxe` now uses the `conditions`
  list key (the legacy singular `condition` still loads). README: documented the full command tree (op
  level 2 everywhere), the `wait_for` JSON fields, the Open Parties & Claims compat, that presets don't
  carry equipment items, and a handful of smaller format facts (namespaced type ids, string flag values,
  lenient local parsing, Merge's `in1…inN` ports, the two item fields that refuse `#tags`).
- Validator errors now block saving from the editor (as the README always said); loading stays permissive so
  a broken file can still be opened and fixed. A second client-reported condition (key / screen) in one
  Wait For is an error, not a warning. `random` warns when an output is wired past its `weights`.
- `presentation` on a dialog node only accepts `screen`, `world_anchored`, `in_world` or `pinned`.
- *Talked to the NPC again* is marked Wait-For-only, so the validator warns when it sits in a Condition node.
- Presets: spawning rewrites `open_dialog` targets to the redirected `world:` ids; re-exporting keeps an
  existing file's `comment`.
- `/npcs_ld npc spawn preset` and `npc export` take the preset as a resource-location argument, so
  `npcs_ld_example:guide` and `quests/mayor` work unquoted. The `npc set <npc> pose …` subcommand is gone —
  use the pose editor.
- NPC `scale` drives the vanilla `minecraft:generic.scale` attribute: hitbox, eye height and name tag follow
  the model instead of staying player-sized.
- Equipment slot names (`equipment` condition, `hidden_equipment`) fail with a clear codec message; `body`
  is refused.
- `economy_ld:balance`: `max` is unbounded when omitted (was: `0` = no limit), so "at most 0" is expressible.
- `scoreboard` and `puffish_skills:points` default `min` to 0 like every other band condition (was 1).

### Compat
- **FTB Quests: complete / reset now take a whole chapter** alongside a quest or single task — the
  editor's *what* dropdown grows a `chapter` entry with an `@ftb_chapters` picker, and in JSON
  `"target": "chapter"` works on both actions. Complete fills every task of every quest in the
  chapter; reset goes through FTB's own cascade, so it also clears claimed rewards quest by quest.

### Free-walk quests
- **A parked wait survives relogs and server restarts.** A conversation sitting in a Wait / Wait For is
  put away (`world/data/npcs_ld/parked.dat`) when the player disconnects or the server stops, and picked
  back up on join: the pinned line reappears, the wait re-arms, counting steps resume at their "3 / 5"
  (even though the tallies behind some of them are in-memory and restart at zero), and time spent offline
  does not count against the timeout. A record whose dialog was edited out from under it is dropped
  quietly. Conversations quit mid-line are not kept — the next click starts over through the entry
  conditions, as before.
- **Side conversations no longer kill a quest step.** Clicking a different NPC mid-wait used to replace
  (and lose) the parked conversation; now the quest is parked like a relog does it and comes back the
  moment the side conversation ends, however it ends. Detours nest — parked conversations stack per
  player (up to 8, oldest dropped) and unwind newest-first, on rejoin too. Starting the *same* dialog
  fresh supersedes its parked copies, so a stale step cannot resurface and re-run its reward actions.
- **`/npcs_ld dialog pause | continue | end [player]`** — the same parking by hand: `pause` puts the
  conversation away (any state, a mid-line one included), `continue` restores it exactly where it stood,
  and `end` kills it for good, active or parked — the unstick command.
- **A keybind to tuck the pinned panel away** (unbound by default — Controls → "NPCs LD"). Client-side
  cosmetic only: text keeps typing, `auto_continue` keeps pacing, the server wait keeps watching, and the
  panel shows itself again when a new line arrives.
- **`pinned` presentation**: the dialog hovers at a fixed HUD spot (bundled `npcs_ld:pinned` style:
  mid-right) while the player moves freely. It takes no input at all and survives other screens opening;
  lines advance via `auto_continue` or a Wait For. The validator flags pinned lines that could dead-end
  (options wired, or `next` without auto-continue).
- **Wait For node** (`wait_for`): parks the conversation until any condition passes (`success`) or a
  timeout runs out (`timeout`, 0 = forever). Polled server-side every few ticks, only for players actually
  parked in one. Its **abandon radius** (default 64 blocks from where the conversation started, 0 = off)
  quietly closes the session of a player who wandered off — pinned overlays have no close button.
- **Re-click = signal**: right-clicking the NPC while its conversation is parked in a Wait For no longer
  restarts the dialog; it raises the new *talked to the NPC again* condition instead ("come back and talk
  to me" steps). A non-parked conversation keeps the old restart behavior.
- New conditions: **screen / menu open** (any container screen or one menu id, e.g. `minecraft:crafting`),
  **using item** (holding RMB — drawing a bow, blocking, eating; optional item/`#tag` + minimum hold
  ticks), **talked to the NPC again**, **near the NPC** (blocks from the NPC / conversation start).
- Bundled worked example: **`npcs_ld:tutorial_pickaxe`** — an NPC teaching how to craft a wooden pickaxe
  through pinned steps and menu/item/talked-again waits, with one shared timeout ending.
- Editor: Wait For in the palette and inspector (condition picker, timeout, abandon radius), `pinned` in
  the presentation dropdown and style editor, a `@menus` suggestion picker for menu ids.
- **Pinned draws over screens**: a new VectorLib render stage (Fabric screen events / NeoForge
  `ScreenEvent.Render.Post`) keeps the pinned overlay visible on top of any open screen — crafting table,
  quest book, skills screen — instead of underneath it; and a pinned line no longer shows the unclickable
  `[continue]` row.
- **No missed early completions**: the canonical step is now a Split showing the pinned line on one branch
  and arming the Wait For on the other in the same walk (the tutorial was restructured to it), and a
  wait_for whose condition is already true passes straight through instead of parking.
- **Client-reported conditions** (Wait For only): *key pressed / held* — matches whatever key each player
  has a mapping bound to (`key.inventory`, `key.zoomify.zoom`, …), with a minimum hold time — and *screen
  open* — any screen, a registered alias (`inventory`; the FTB/Puffish compats add `ftbquests:book` and
  `puffish_skills:screen`), or a class name. Shipped to the client when the wait arms, watched per frame,
  answered with one packet; trusted, so tutorial glue rather than anti-cheat.
- **`{key:key.inventory}` text placeholder**: renders as the key actually bound on each player's client.
  Editor pickers: `@keys` (every key mapping with its current binding), `@screens` (registered aliases).
- **close open screen action**: shuts whatever screen the player has open the way Esc would — the only way
  to close screens with no server handle (FTB's quest book, Puffish's skills screen). Never the dialog itself.
- *distance to the NPC* condition is now a `min`/`max` band (within / beyond / between), not just "within".
- **Counting conditions**: *broke blocks* and *killed entities* — an id or `#tag` (`#minecraft:logs`,
  `#minecraft:skeletons`) plus an amount, read from vanilla per-player statistics. In a Wait For they count
  from the moment the wait starts; in a Condition node they check the lifetime total. (Creative block
  breaks don't increment the vanilla statistic.) Pickers: `@blocks`, `@entity_types` (tags included).
- **Pinned lines flow on by themselves**: a pinned line with no auto-continue (and no options) hands the
  flow straight to the next node in the same walk — a Wait For behind it is armed the instant the line
  appears, so a step done while the text is still typing counts and the next line replaces it at once. The
  tutorial is a straight line again (no Splits), with a new first step: punch a log (`block_broken` on
  `#minecraft:logs`).
- **EMI + pinned dialogs**: the EMI plugin registers the pinned overlay's rectangle as an exclusion area,
  so EMI reflows its item pages around the hovering dialog instead of hiding stacks underneath it.
- **Spell Engine: *spells known (count)*** (`spell_engine:spell_count`) — a counting condition over the
  player's distinct spells (held item / spell book / anywhere). Behind a Wait For it means "bind N *more*
  spells from now" (snapshotted when the wait arms), which makes the spell-binding tutorial step correct
  even for players with full books; in a Condition node it is the absolute total.
- **Open Parties and Claims compat** (both loaders, from one common compat class like the rest):
  - ***standing in a claim*** (`openpartiesandclaims:in_claim`) — who owns the chunk the player is in:
    `any` claim, their `own`, a `party` member's, an `ally`'s (the owner's party allies the player's —
    OPAC allies are one-directional), a `server` claim, or `wilderness`.
  - ***claimed chunks (count)*** (`openpartiesandclaims:claim_count`) — counting condition over the
    player's claimed (or, with `forceload`, forceloaded) chunks. Behind a Wait For: "claim N *more*
    chunks from now" — the "go claim your first chunk" tutorial step, correct for landowners too.
  - ***chunks claimed (wait for only)*** (`openpartiesandclaims:chunks_claimed`) — counts successful
    claim *events* (fed by OPAC's claim-action listener), not the net total, so a player at their claim
    limit can unclaim and reclaim a chunk to pass the step — `claim_count`'s net growth would stay zero.
  - ***grant bonus claims*** (`openpartiesandclaims:bonus_claims`) — quest reward that raises (or
    lowers — deltas stack) the player's bonus chunk-claim / forceload allowance in their OPAC config.
  - ***unclaim ALL player chunks*** (`openpartiesandclaims:unclaim_all`) — removes every claim the
    player owns, optionally only in one dimension, so tutorial practice claims don't litter the map.
    Direct unclaim (no distance/limit rules); server claims and other players are untouched.
- **Wait For can hold several conditions** — "wait until the player has dealt damage AND cast a spell"
  is one Wait For node now: add conditions in the inspector and pick *all conditions* or *any one
  condition*. Counting conditions each keep their own from-now baseline, and the progress bar follows
  the first unfinished one, moving on as each completes. Old graphs load unchanged (the single
  `condition` field still parses). This replaces the tempting-but-broken Split → two Wait Fors → AND
  Gate shape, which never worked: one conversation can only park in one wait, so the second branch was
  silently skipped, and a Gate's true/false reads value wires, not arriving flow. The validator also
  warns on a Wait For with no conditions and on more than one client-reported (key / screen) condition
  in the same wait — only the first is watched.
- **Editor: Wait For conditions now edit like the Action node's list** — one compact row per condition
  (hold ≡ to reorder, Edit, ✕), each condition in its own popup, and *+ add condition ▾* picks the type
  straight from a menu — instead of every condition's full form stacked in the panel. Order matters with
  several counting conditions (the progress bar and the client watch follow the first), so reordering is
  a drag. The node on the canvas lists every condition too. The shared popup form also gives the Action
  editor the multi-select picker for list fields (e.g. Spell Engine's spell lists) it was missing.
- **New condition: *teleported via waystone*** (`waystones:teleported`) — counts successful
  waystone teleports (fed by Waystones' teleport event), to one named waystone or any at all, however the
  warp was started — touching a waystone, a warp scroll, or this compat's own *teleport to waystone*
  action. "Use the waystone to travel to the village" as a Wait For step.
- **New condition: *used items*** (`npcs_ld:item_used`) — the *using item* condition watches the
  held-right-click state, which instant-use items (eye of ender, ender pearl, snowball, splash potion)
  never enter, so it could not see them. This one reads the vanilla "items used" statistic instead,
  which such items award the moment the use actually lands (a shot bow and finished food count too —
  the stat, not the click). Same shape as *broke blocks*: item or `#tag`, counting, so behind a Wait
  For it means "use it N more times from now".
- **Fixed: armor was invisible on humanoid NPCs** — the player-model renderer had layers for held items
  and head blocks but no armor layer, so equipped armor (and elytra) never drew; mob-model NPCs were
  unaffected. Humanoid NPCs now use the player's armor and elytra layers; armor follows custom poses
  and scale, and per-slot hidden equipment still renders bare.
- **Fixed: wiring a dialog's options through a Group falsely errored** on both sides of the boundary
  ("'options' port must connect to option, condition or gate nodes" outside, "options may only be
  connected from…" inside). The option-wiring rules now look *through* group pins at what the edge
  actually reaches: options → group pin → option nodes inside is as legal as wiring them directly,
  in either direction, nested groups included. Real mistakes still error — options into a group whose
  pin feeds a plain dialog is caught through the boundary, with the offending node now visible.
- **Fixed: a pinned dialog survived leaving the server** and kept hovering over the title and
  server-list screens. The HUD hook that notices the world went away stops firing outside a world,
  while the pinned overlay draws over *any* screen. The dialog state now drops on VectorLib 0.2.2's
  new client `DISCONNECTED` event (which also hides all overlays library-side). Needs VectorLib 0.2.2.
- **Fixed: re-clicking the NPC after its chunk reloaded restarted the dialog** — the parked-session check
  compared entity instances; walking far enough away mid-quest hands the returning player a freshly loaded
  NPC instance, so the "talk to me again" click started over instead of continuing. Matched by UUID now
  (the *is talking to NPC* condition had the same latent bug).

## 0.1.0 — first release (Fabric + NeoForge 1.21.1)

### Loaders
- Fabric and NeoForge jars from one `common` module; VectorLib is jar-in-jar bundled in both.
- NeoForge: registration goes through `RegistryHelper` suppliers (NeoForge only lets entity types and items be
  built inside its `RegisterEvent`), payloads via `RegisterPayloadHandlersEvent`, reload listeners via
  `AddReloadListenerEvent` / `RegisterClientReloadListenersEvent`. Addons plug in as `ServiceLoader`
  providers of `NpcsLdAddon` / `NpcsLdClientAddon` instead of Fabric entrypoints.
- Not yet on NeoForge: the Pufferfish's Skills / FTB Quests / Spell Engine / EMI integrations.
- BusyLib compat (both loaders): **player busy** condition — overall or for one reason
  (`duels_ld:duel`, `arenas_ld:dungeon`, …), so NPCs can refuse to talk mid-duel or mid-dungeon.

The initial release: NPCs with node-graph dialogs, all editable in-game.

### NPCs
- Spawnable NPC entity with player models (classic/slim, auto-detected), skins from the bundled set, any
  player's name, or a PNG URL; scale, invulnerability, no-gravity, silent.
- Mob models: render the NPC as any living mob (skeleton, blaze, villager, …) — equipment, rotation and
  scale carry over; picked from a searchable list in the NPC editor.
- In-game NPC editor (head button in the dialog editor): name with color codes, skin, special flags.
- In-game style editor: take any style, drag and scale a live test dialog into place (or set the world-mode
  numbers), and save it as `config:<name>` — a complete style file that also works in a resource pack.
- Pose editor with Default / Basic / Advanced / Custom tabs: named poses, per-part rotation / offset /
  scale sliders, part visibility, a personal pose library (`config/npcs_ld/poses`).
- Equipment editor: dress NPCs from your inventory (any item in any slot), per-slot render hiding.

### Dialogs
- Node-graph conversations: dialog, option, condition, action, gate, wait and group nodes; entry wires with
  conditional starts and dialog priorities; boolean value wires into gates.
- Groups with Satisfactory-style input/output pins (flow and value) on side rails.
- Node types: dialog, option, condition, action, gate, wait (ticks/seconds/minutes/hours/days), random
  (weighted outputs — wire the ⊕ port to add one), split (runs every wired exit) and merge (many wires in,
  one out), note (editor-only stickies), passive entry and bubble (idle loops in the same file as the
  conversation), and groups.
- Conditions: flags (set / equals / numeric compares), items (with `#tag` and data-component matching),
  equipment & held item, advancements, health, XP level, permission level, time of day, weather,
  biome, dimension, scoreboard value, is talking to NPC (this one / any).
- Actions: give / take items (with data components), run command (as NPC / player / server), flag math
  (set / add / subtract / clear), messages (chat / actionbar / title, rich text), play sound (searchable
  id picker; at NPC or player; everyone or just the player), set NPC pose (presets or your saved poses),
  teleport, give/take XP, grant/revoke advancements, open / close dialog — in reorderable, titled lists.
- Addon API: `npcs_ld` / `npcs_ld_client` entrypoints for registering custom conditions, actions and
  nodes — see `API.md`.
- Placeholders resolved server-side: `{player}`, `{player_uuid}`, `{npc}`, `{npc_uuid}`, `{x}` `{y}` `{z}`.
- Per-dialog and per-node styles and presentations (screen, world-anchored, in-world). One style file
  themes both the dialog panel and the NPC's speech bubbles (`bubble` section: panel or rounded box,
  colours, padding, tail, world scale and height); bubbles can override the style per node, and each has a
  "show through walls" toggle, off by default. The presentation now
  decides whether the player is held in place: screen and world-anchored always lock, in-world never does —
  it lets the player keep walking and is answered by clicking the billboard (hit-tested as a real quad in
  the level, so it hovers and clicks where you point). In-world leaves the number keys and Space alone, Esc
  leaves the conversation, and walking away from the NPC closes it.
- Dialog nodes can continue by themselves after N ticks once their text has finished typing, while no
  option can be picked.
- Idle loops: a Passive Entry node starts a chain the NPC walks on its own, showing Bubble nodes as speech
  bubbles above its head — with per-bubble duration and range, and a `visible` input tested per player. The
  loop runs once per nearby player, so a hidden bubble costs its audience no time and leaves no gap, and
  conditions inside the loop are evaluated for each listener.

### Editor
- Full-screen graph editor: pan/zoom, band select, sticky wires, reroute points, undo/redo, copy/paste,
  group drill-down with breadcrumbs, validation badges and a Problems list.
- Wire styles (curves / direct / 2D), snap-to-grid with live preview and apply-to-existing.
- Rich text editor for dialog text (`&`-codes, hex colors), searchable pickers, item picker with your
  inventory and optional EMI drag & drop.
- One-file NPC presets: appearance + all dialogs in a single JSON, spawnable by command. Loadable from
  datapacks (`data/<ns>/npc_presets/`) as well as the config and world folders, all with subfolders.

### Integration
- Optional EMI support (item picker side panels + drag & drop). Requires VectorLib (bundled).
- Optional compat, each active only when its mod is present: Pufferfish's Skills (skill / category / points / level / xp
  conditions; unlock, lock, give or take points / xp / % of the current level, reset, open screen), FTB Quests (quest state condition; complete
  quest or task, claim reward, open book — plus a *Talk to NPC* quest task), Spell Engine (has-spells
  condition — any / all / at least N of a picked set — over held item / spell book / all sources; add or
  remove a set of spells). Multi-id fields use a searchable checkbox picker with the chosen ones pinned on top.
- Condition and action pickers are grouped by mod (Vanilla first). A vanilla `attribute value` condition
  covers any registered attribute, Spell Power's included.
- Addon API: `DialogEvents` (conversation started / ended), `Forms.group`, `SuggestionPicker.register`.
