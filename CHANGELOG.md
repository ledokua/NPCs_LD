# Changelog

## 1.3.1 — what an audit found

**Conversations**

- **An answer is judged when it is given**, not only when it is shown.
- **An option behind "this or that"** was missing when the first of the two did not hold.
- **Waits stand still on the death screen**, so nothing is given into a grave.
- **A node that could be read only in part** (an item of a mod that is gone, a typo) ends the conversation and
  says so in the log.
- **An error in an action, a listener or another mod** closes that conversation instead of stopping the server.
- A conversation that waits is written with every autosave, and one whose dialog file is broken is kept until
  the file is mended.
- Gates wired in a circle are an error in the checks, and can't hold up the server any more.
- **A key held since before a line appeared doesn't answer it**: jumping or a hotbar key skipped lines unread.
- A line that opens as a window closes an open chest properly first, so the item on the cursor is not lost, and
  a message being typed comes back with the Up key. During the end credits it waits like on the death screen.

**Quests**

- **Taking one side fails the other**, as `closes` always said. The answer names the quests it fails before the
  player gives it. There is no way back while the other side is held, and a completed one closes the other.
- **Completed once is enough** for the quests that come after: repeating one locks nothing.
- **Editing a quest keeps everybody's counts.** Objectives keep what was counted for them wherever they move,
  a broken file changes nothing, and a player whose step was taken out goes back to the one before.
- **A quest's own line no longer waits for an old *Wait For*.** The wait steps aside and comes back.
- An end that is out of reach takes nothing, and optional things are taken only when they are enough.

**NPCs**

- **Fishing rods and explosions don't move them.** Name tags are not used up on them, and machines that act in
  a player's name can't talk to them.
- **The NPC wand opens the editor again** instead of starting a conversation.
- Players read a neutral line when an NPC has nothing to say; what is wrong is in the log.
- NPC data that can't be read is kept as it is instead of being replaced by a plain NPC.
- A preset that replaces a different dialog keeps a copy of it and says so.
- A mob model that can't be drawn gets the player model instead of stopping the game, and worlds left behind
  are no longer kept in memory by NPCs with a mob model. A skin that didn't load is asked for again later.

**Editor**

- **Unsaved work is not lost**: closing asks, and what death, a dialog line or a lost connection took away is
  offered when that dialog is opened again.
- Numbers the file format doesn't take are held within their limits; a value that still can't be written is
  named in the status line instead of stopping the game. A dialog this client can't read isn't opened as an
  empty one that could be saved over it.
- "Saved" is said of the dialog only when the dialog was saved, and later changes stay unsaved.
- Two people at one NPC keep each other's changes. Styles and poses ask before they replace one.
- Notes in the editor's windows and panels stay inside their box.
- Smaller fixes: item data with a typing mistake stays as it was, a Wait node keeps its unit, undo after moving
  a wire, lang keys of nodes with the same id in different groups, *press a key* for keys without a key code.

**Saved data**

- **A player who leaves is saved at once**, with flags, quests, reputation and waits. Everybody else keeps the
  state their own player file has.
- Data files and everything the editor writes are replaced in one go; the version before stays beside the data
  files as `.dat_old`. One that can't be read is kept, and named in the log.
- Saving a dialog, over a file that could not be read completely, keeps a copy of that file.
- On Fabric a player who left was taken care of outside the server's own thread.

**Other mods**

- **Economy_LD:** what a dialog is taking counts as gone at once. Failed payments are logged. Balance checks
  only read, at most once a second for each player.
- **Waystones:** a name that several waystones have means the global one, then one without an owner, then the
  nearest. `"120 64 -8"` or the UUID names exactly one.
- **VectorLib 0.7.4** (bundled): overlays are cleared once the world is really gone, also when a proxy moves the
  player on; F1 hides pinned lines with the rest of the screen; emoji and long pastes in text fields.

## 1.3.0 — quests and reputation in dialogs, with a journal

- **Quests made in dialogs.** Four new nodes (*Quest*, *Quest step*, *Quest end*, *Quest fails*) turn a dialog
  into a quest with objectives, deadlines, repeats and quests that open or close one another. A step can go on
  by itself wherever the player is, and a quest may have several endings with different NPCs. Ready quests are
  put in with two clicks, and one's own can be kept as templates.
- **Reputation.** An NPC or a group of them regards each player in named levels. Endings, an action and
  commands change it, a condition asks for it, and ties pass a share on to friends and rivals. It is optional
  for every NPC.
- **An overview for authors**: `/npcs_ld quests editor` with all quests by branch, a map where links are drawn
  by dragging, reputations, and a switch for every part. `/npcs_ld quests …` and `/npcs_ld reputation …` do
  the same from the console.
- **NPCs only some players see**: `visible_when` takes any conditions.
- **The journal** got a map with a branch for every NPC, a page for standings, failed quests, deadlines and
  search.
- **Two authors, one dialog.** Saving a dialog somebody else saved since you opened it asks first, instead of
  putting yours over theirs. The same when *Save as* meets a dialog that is there already.
- **Fix: a name could lead out of its folder.** Ids with `..` in them are refused wherever the editor writes a
  file (dialogs, presets, styles, poses, quests).
- **Fix: a skin that isn't there, or not yet, showed Steve's narrow texture on the wide model.**
- Servers without quests are not concerned: nothing is sent, nothing is shown.
- **Fix: the world's data folder was looked for on the disk with every read of a player's flags.** Once at the
  start is enough.
- **Quest journal, quest list and marks for addons.** Mods with quests of their own can hand them to NPCs_LD
  and players read them in one place: a parchment **journal** (`/npcs_ld journal`, or a key of their choice) with the quests by category,
  their text, objectives, rewards and the way to whoever gave them; a **quest list** at the edge of the screen
  with counters, distance and an arrow; and **marks over NPCs** — a gold "!" for a quest to take, a green "?"
  for a reward to collect, a grey "?" while the quest is under way. Everything is each player's choice: any
  quest can be taken off the screen, a second key hides the whole list, and the journal's settings hold when
  it shows (always, when something changes, never), its side, height, size and background, and the marks.
  Dialogs, pinned lines and Wait For steps work as before. Addons call `QuestJournal.set(player, source,
  entries)` from the server — see `API.md`. The screen alias `npcs_ld:journal` works in *screen open*
  conditions.
- **Skins from mods and resource packs.** A bundled skin's name may now be a texture: `my_pack:npc/baker` is
  `assets/my_pack/textures/npc/baker.png` (the `{image:}` rules). It works in presets, in the NPC editor and in
  `/npcs_ld npc set <npc> skin default my_pack:npc/baker`; a client without that pack sees Steve.
- Needs VectorLib 0.7.2 (bundled), for its settings pages.
- Update the server and the clients together.

## 1.2.0

- **Combat Roll compat.** A new Wait For condition, **rolls made** (`combat_roll:roll`, `amount`), waits until the
  player really rolls N times — counted from when the wait starts, from Combat Roll's own server event, so a press
  on cooldown or in mid-air doesn't count. It registers only when Combat Roll is installed (Fabric or NeoForge).

## 1.1.1

- **Click through pinned lines on screens.** While a screen is open (the Hub, a quest book), a pinned line that
  continues by itself (has auto-continue) also takes the left click, like a game tutorial: the first click finishes
  the typing, the next moves on at once instead of waiting out the timer, and the screen doesn't get the click. In
  the world clicks stay the player's (pinned lines also run free-walk quests), and lines that lead into a Wait For
  never take clicks. Give such reading lines a generous timer (30 s) and let players click through.
- **Fix: "open the world map" waits never passed.** Client-reported Wait For conditions (*screen open*, *key
  pressed*, *screen part shown*) were checked from the HUD's render pass, which didn't run while Xaero's world map
  was open. They're now checked every client tick, whatever is on screen. Auto-continue and the walk-around leash
  also run after a screen when the HUD isn't drawn.

## 1.1.0 — screen-part spotlights; rich text shared through VectorLib

- **Point at screen parts.** A Dialog line's new **highlight** field spotlights a named part of the open
  VectorLib screen while the line shows — the rest dims, the part glows — and a new client-reported condition,
  **screen part shown** (`npcs_ld:part_shown`), waits until a part is visible ("open your mail" passes once the
  mail page shows). Parts are named by the mod that draws the screen (Eden_LD names its whole Hub); the editor
  lists them. Needs VectorLib 0.6.0 (bundled).

- **The rich text editor and Markdown now live in VectorLib** (0.2.7, bundled), so other mods share one copy:
  `MarkdownText`, `TextSize`, the Markdown toolbar edits and the editor popup moved to VectorLib's
  `net.ledok.vectorlib.text` / `client.text`. NPCs_LD plugs its placeholders ({PH} menu with the `{t:}`, `{key:}`,
  `{item:}` and `{image:}` pickers), its placeholder preview and the styled dialog/bubble preview into it. Nothing
  changes in play or in the editor, and stored texts read and save byte-identical. Addons that imported
  `net.ledok.npcsld.util.MarkdownText` or `TextSize` import them from `net.ledok.vectorlib.text` instead.

## 1.0.0 — first public release (Fabric + NeoForge 1.21.1)

NPCs with node-graph dialogs, authored entirely in-game. What ships:

- **Node-graph dialog editor** — a full-screen editor for conversations: dialog lines, player options,
  conditions and boolean gates, actions, waits, random / split / merge, nested groups with pins, sticky
  notes; undo/redo, a cross-dialog clipboard, branch-colored wires, snap-to-grid and a Problems list
  (errors block saving, warnings don't).
- **Markdown text** — bold, italic, underline, strikethrough, obfuscated, color and size spans, headings
  and subtext in every text players read, with a rich text editor: toolbar, color picker, live styled
  previews.
- **Placeholders** — `{player}`, `{npc}`, positions; `{key:…}` shows each player's real key binding;
  `{t:…}` server-held translations so every player reads their own language; inline items `{item:…}` with
  vanilla tooltips, item tags, pictures `{image:…}`, `{player_head}` / `{npc_head}`, and block-sized
  images the way quest books show them.
- **Free-walk quests** — pinned lines plus Wait For nodes: "go do X, I'll wait" steps with live progress
  rows, timeouts and an abandon radius; parked waits survive relogs and server restarts, side
  conversations nest and come back, counting steps resume mid-count. Client-reported conditions cover
  keys and modded screens.
- **Four presentations** — `screen`, `world_anchored`, `in_world` (keep walking), and a `pinned` HUD
  overlay that stays on top of other screens; speech bubbles and idle loops for ambient NPCs.
- **NPC editor** — player or any living mob model, skins by name or URL, a pose editor with saved poses,
  equipment, scale; one-file NPC presets carrying the appearance and every dialog the NPC uses.
- **Styles** — nine-slice themed dialog panels and bubbles from resource packs (`default`, `holo`,
  `parchment` bundled), plus an in-game style editor that saves ready-to-ship style files.
- **Compat, all optional** — Pufferfish's Skills, FTB Quests (including a *Talk to NPC* task), Spell
  Engine, Waystones, Open Parties & Claims, Dungeon Difficulty, Trinkets, Economy_LD, EMI, BusyLib.
- **Addon API** — other mods can register their own conditions, actions and node types (`API.md`).
