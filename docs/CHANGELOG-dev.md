# Development history (pre-release)

Internal changelog from before the first public release. The public one starts fresh at
[`CHANGELOG.md`](../CHANGELOG.md) 1.0.0; new entries go there, under `## Unreleased`, as before.

## 0.2.0 — Markdown text, inline icons & images, waits that survive restarts (Fabric + NeoForge 1.21.1)

### Dialogs
- **Markdown text everywhere.** Dialog lines and speaker names, options, speech bubbles, `message` actions
  (chat, action bar and title), NPC names, wait-for progress labels and the values of `{t:}` translation keys
  are written in Discord-flavored Markdown: `**bold**`, `*italic*`, `***bold italic***`, `__underline__`,
  `~~strikethrough~~` and `||obfuscated||`, with backslash escapes (`\*`, `\_`, `\{`…), color spans
  `{#ff8800}…{/}`, size spans `{size:1.5}…{/}` and `#`/`##`/`###`/`-#` headings at the start of a line. A marker
  must touch the text it wraps, single underscores never style (`snake_case` is safe), and anything left
  unclosed shows as written. Other placeholders are never read as Markdown, a name filled into `{player}` can't
  style the line, and `\{player}` shows `{player}` unfilled. Hand-written dialog, preset and message JSON use
  Markdown strings (`"text": "Hi, I am {#ff8800}**Bram**{/}"`) and the editor saves texts that way; what
  Markdown can't express (a translation with arguments, click or hover events, a font) is still written as a
  JSON text component, and existing objects load as before — inside one, strings are plain text. One lang key
  can now hold a whole styled line: `{t:}` values are Markdown whether the server's npc_lang tables answer them
  or the player's own resource packs do, and `message` actions are now resolved on each client, so their
  unknown keys (titles included) come from the player's own language too. `/npcs_ld npc spawn <name>` and
  `npc set <npc> name` take Markdown. The validator warns about a span never closed, a `{/}` closing nothing,
  malformed colors and sizes, sizes outside 0.5–4, and headings or sizes where text is drawn at normal size
  (options, speaker names, progress labels, messages). The `&`-code formatting is gone: `&6`, `&l`,
  `&#RRGGBB` now show as typed — rewrite them as Markdown (`{#ffaa00}…{/}`, `**…**`). Vanilla's `§` codes are
  dropped as a text is read — each `§` with the character after it, in Markdown strings and component objects
  alike — so they can't style anything either.
- **Headings and text sizes.** `# ` draws the rest of a line at twice the size, `## ` at 1.5×, `### ` at 1.25×,
  and `-# ` subtext at 0.75× in a muted color (an explicit color span wins over the mute); `{size:1.5}…{/}`
  sizes any part of a line from 0.5 to 4, nests with color spans and is closed by the same `{/}`. Sized text
  wraps by its real width, shares a baseline with the text beside it and makes its line taller (with room for
  accented capitals such as Ї and É), in dialog lines, speech bubbles (which grow to fit), the history log and
  the editor's previews. Shadows, obfuscated letters, Cyrillic and every other script scale with it, and so do
  item icons, pictures, heads and blocks inside a sized run, whose tooltips still line up. The typewriter now
  lays a line out once and reveals it letter by letter, so lines no longer jump when a bigger word starts to
  appear. Options, speaker names and progress labels stay one normal-size line, and chat, action bar, title and
  name tags are drawn by vanilla, so sizes don't apply there and the validator says so.
  Needs VectorLib 0.2.4 (sized text runs).
- **Items inline in dialog text: `{item:minecraft:diamond_sword}`.** The placeholder draws the item's
  icon right in the sentence, sized to the line, and `{item:minecraft:carrot|x12}` adds a count after it.
  Arguments go after `|` in any order, recognized by shape; `64x64` sizes and `left`/`center`/`right`/
  `fit` positions make it a block on a line of its own (below).
  Resolved on each client at display time (like `{key:}`), so it works in lines, options, speaker names,
  speech bubbles, wait-for progress labels and the history log; hovering an icon in the dialog screen
  shows the vanilla item tooltip. Wrapping, alignment and the typewriter treat the icon as one character.
  In `message` actions (chat, action bar, title) it becomes the item's hoverable `[Name]` instead, since
  vanilla cannot draw icons there. A placeholder naming no item, or a malformed one, stays as written;
  unknown arguments are ignored. The validator warns about all of these — in `message` action texts too.
- **Item tags inline: `{item:#minecraft:logs}`.** The icon shows the tag's items in turn, one a second, the
  way recipe viewers show tags, and its tooltip names the tag. In `message` actions it becomes the tag's
  name (the client's `tag.item.*` translation when there is one, else `#minecraft:logs`) with its items
  listed on hover. The `{PH}` menu's item picker inserts a tag when you type `#`. An unknown or empty tag
  stays as written, and the validator warns: datapack dialogs are checked once the server has bound its
  tags, at startup and after every `/reload`, and a tag a reload removed counts as unknown.
  Needs VectorLib 0.2.4.
- **Images inline in dialog text: `{image:minecraft:item/diamond_sword}`.** Draws any PNG from the client's
  resource packs right in the line, at line height, as wide as its proportions make it (up to 128 pixels).
  The `textures/` folder and `.png` may be left out; animated textures play, and see-through bubbles show
  their images through walls too. Works in lines, options, speaker names, speech bubbles, wait-for progress
  labels and the history log. A texture the player's packs don't have stays as written.
  Chat, action bar and title messages cannot draw images, so the validator warns about one in a `message`
  action, as it does about unknown arguments and malformed placeholders.
- **Pictures and items as blocks: `{image:minecraft:block/enchanting_table_top|64x64}`.** Written with a size
  (`64x64`) or a position (`left`, `center`, `right`, `fit`), an image or item gets a line of its own, the way
  quest books show pictures. Line breaks are added around it (and stray spaces dropped), so it can be written
  mid-sentence. It is centered unless positioned; `fit` stretches it across the text's width, and anything
  wider than the text shrinks to fit, proportions kept. Without a size a picture keeps its own and an item is
  a hotbar slot big; a block item with a count shows it at its corner. Blocks work in dialog lines, speech
  bubbles (which widen to hold them) and the history log, which now scrolls smoothly past them; the typewriter
  reaches one like a single letter. Options, speaker names and progress labels are one line, so there they
  stay inline and the validator warns; in `message` actions sizes do nothing, and it warns too. The text
  editor previews an option's text as one line.
  Needs VectorLib 0.2.4 (taller text lines).
- **The reader's own face: `{player_head}`.** Draws the viewing player's head — the skin's face with its hat
  layer — right in the line, like a small square picture. Each client draws its own player, so in a speech
  bubble every viewer sees their own face, the way `{player}` shows each their own name. The skin is read when
  drawn, so one that finishes loading after the dialog opened appears without reopening it. A size or position
  (`{player_head|32x32|left}`) makes it a block on its own line, as with pictures (16×16 unsized); counts and
  light levels don't apply. Works in lines, options, speaker names, speech bubbles (see-through ones too),
  wait-for progress labels and the history log. Chat, action bar and title messages cannot draw it, so it stays
  as written there; the validator warns about that, about unknown arguments, sized heads in one-line text and
  malformed placeholders. The `{PH}` menu offers it in dialog text.
- **The talking NPC's face: `{npc_head}`.** Written and sized just like `{player_head}` (`{npc_head|32x32|left}`),
  it draws the face of the NPC who is talking, the same for everyone. In a conversation that is the
  conversation's NPC — in lines, options, speaker names, wait-for progress labels and the history log, which
  keeps the face after the NPC unloads — and in a speech bubble the bubble's own NPC; the editor's text previews
  and ▶ preview use the NPC being edited. The face comes from the NPC's skin setting (for mob-model NPCs too, as
  the NPC panel shows it), and a player or URL skin that finishes loading later appears by itself. With no NPC —
  a dialog opened by command, an NPC not loaded on your client, an editor without one — the default skin's face
  shows. The server fills `{npc}` but leaves `{npc_head}` alone, `{t:}` values included. Chat, action bar and
  title messages cannot draw it, so it stays as written there and the validator warns, as it does about unknown
  arguments, sized heads in one-line text and malformed placeholders. The `{PH}` menu offers it in dialog text.
- **Items in the world are lit like on screen, at a set brightness.** Items in speech bubbles and `in_world`
  dialogs took the world's directional lighting, so their shading shifted as you walked around a bubble and
  they looked darker than their screen icons. They are now shaded like their HUD icon and drawn at a fixed
  brightness, the same by day or night: a light level from 0 to 15 set by the style (`bubble.item_light`,
  `placement.item_light`, default 8 — about half as bright as on screen) or for one item with `|light12`. The
  style editor has an item light slider for `in_world` dialogs. Pictures are unaffected.
- **`{key:}` resolves everywhere dialog text is shown.** The history log logged the player's own picked
  answers raw (`I'll press {key:key.inventory}` instead of `I'll press E`) — it read the option text from
  the unresolved server payload. Speech bubbles and wait-for progress labels never ran the client pass at
  all. All three now go through the same display-time pass as dialog lines.

### Editor
- **Opening a group centers the view on its content.** Entering a group no longer inherits whatever spot
  of the outer graph happened to be on screen: the view starts centered on the origin, where Ctrl+G puts
  a group's nodes. Going back restores the outer view exactly as it was left, zoom included.
- **Markdown toolbar and a color picker in the text editor.** **B**, *I*, U, S and ▒ toggle bold, italic,
  underline, strikethrough and obfuscated on the selection: a style already on the whole selection comes off
  just there (unbolding one word of `**hello world**` gives `**hello** world`), otherwise it goes on, merging
  with the runs of that style it touches; over several lines each line is styled on its own, and with nothing
  selected an empty marker pair is inserted around the cursor. The editor reads the styles from the text as it
  is parsed, never by counting stars, and when an edit couldn't show exactly what was asked it writes the text
  as tidy Markdown instead. One color button, showing the last color picked, opens a color picker (a
  saturation/value square, a hue bar, a hex field, the 16 vanilla chat colors and your recent colors): picking
  wraps the selection in `{#rrggbb}…{/}` (or recolors the span already around it, or inserts an empty span at
  the cursor) and **None** removes that span. The 16 color swatches and the `&r` button are replaced by it.
  For dialog lines and bubbles an **Aa ▾** menu makes the touched lines headings (`#`, `##`, `###`), subtext
  (`-#`) or normal text again, and **Size…** wraps the selection in a `{size:}` span picked on a slider, or
  removes one. The hint under the source lists the Markdown the text takes.
- **`{PH}` placeholder menu in the text editor.** The toolbar's `{PH}` button lists the placeholders the
  edited text supports and inserts one at the cursor: `{player}`, `{npc}`, their UUIDs, `{x} {y} {z}` and
  `{t:}` everywhere, `{key:}`, `{image:}`, `{player_head}` and `{npc_head}` only in dialog text (lines, options, bubbles), `{item:}` in
  dialog text and message actions. `{item:}` opens the item picker, `{image:}` the image picker, `{key:}` the
  key binding picker and `{t:}` the translation key picker; each entry's description sits in a dim right
  column. NPC names, which resolve no placeholders, get no button.
- **The text editor previews dialog text as the real dialog.** Editing a line, an option or a speech bubble
  opens a bigger text editor (source and preview side by side on wide screens, stacked on narrow ones) whose
  preview is the styled panel itself: the line with its speaker and its options as the graph wires them (all
  shown enabled, in canvas order, or the continue row), an option inside the line that offers it (alone under
  an empty body when none does yet), a bubble with its body and tail. It is laid out at the style's own width,
  padding, text scale and line spacing, items and pictures included, and only then scaled down to fit — so it
  wraps exactly as in play, with the scale shown when shrunk — and scrolls when taller than its box. Option
  rows light up under the mouse and item icons show their tooltips. A style dropdown next to it starts at the
  style the text gets in play (the node's, else the NPC's) and tries others without changing the node.
  **▶ preview** shows it over the world at its true size and place — screen and pinned styles where they
  anchor, world-anchored ones over the NPC, `in_world` ones at the screen center (both at the style's screen
  place when the editor has no NPC, as in play), bubbles above the NPC's head (at the screen center while it is
  out of view) — typing with its sounds, with the style dropdown, a replay button and a way back to the text editor.
  NPC names and message texts keep the plain preview.
- **Image picker** for `{image:}`: every PNG texture in your resource packs (vanilla, mods, packs), searchable,
  with the one under the mouse previewed beside the list, its size underneath (and frame count when
  animated). It inserts the short form, `minecraft:item/apple`. A texture only the preview loaded is released
  again as you move on, so browsing thousands of them doesn't fill video memory.
- **Translation key picker** for `{t:}`: every key with its text on the right — the server's npc_lang keys
  first (gold dot), in your language exactly as players get them, then your client's own lang files
  (vanilla, mods, resource packs). The search matches keys and texts; "server keys only" hides the rest.
  Tens of thousands of keys scroll smoothly: the client's lang files are read once in the background.
- **The text editor's preview resolves placeholders**: your own name for `{player}`, the edited NPC's name
  for `{npc}` ("NPC" when the editor isn't attached to one), your position, real item icons with their
  tooltips, your own key bindings. Message texts preview `{item:}` as the chat `[Name]` they become, and
  `{t:}` keys show the server's npc_lang text (fetched when the editor opens, so freshly extracted keys
  count), falling back to your resource packs.
- **Pickers list everything.** The id pickers (sounds, blocks, entity types, spells, key bindings…) no
  longer stop at 100 entries with "… N more — refine the search", and the item picker no longer stops at 40
  (its tag browse cut silently): lists only build the rows on screen, so every entry is there to scroll
  through, and typing no longer rebuilds hundreds of buttons per key. Display names sit on the left with the
  id dimmed on the right, in single- and multi-select pickers alike, and the search matches names too. The
  item picker shows full ids again (the namespace was dropped).
- Menus show a dim right column where it helps: shortcut hints on the node menu (Copy Ctrl+C, Cut Ctrl+X,
  Delete) and Paste, "read-only" in the Load… list, descriptions in the `{PH}` menu. Menus without a set
  width fit their longest entry, and a menu taller than the window scrolls instead of running off it.
- **Wires are colored by branch.** The path from Entry starts white; wherever a node fans out, the
  first wire keeps the color it arrived with and every further wire starts the next of eight palette
  colors, inherited by its whole continuation — each branch becomes one thread the eye can follow.
  Deterministic (walked from Entry in wire-creation order, so only rewiring reshuffles), purely
  client-side (nothing in the dialog file; entry and boolean value wires keep their own colors), and
  a toggle in the editor settings next to the wire style — on by default.
- **The clipboard carries across dialogs**: copy or cut (new: Ctrl+X, also on the node right-click
  menu) nodes — groups included, with everything inside them — open another dialog and paste. Hand-
  picked node ids survive the trip when they're free in the target; clashes get freshened as before.
  Ctrl+V now pastes centered under the cursor (the empty-canvas right-click menu grows a Paste entry),
  while Ctrl+D still duplicates next to the original. Pins are dropped when pasting at root — they
  only mean something inside a group, where a pasted pin becomes a new port.

### Fixes
- **A conversation keeps up with a player who died.** Respawning (after death, or when leaving the End)
  swaps the player for a new one on the server, and a running conversation kept reading the old one until
  the player relogged. A `wait_for` step never saw an item picked up after respawning (`item`, `equipment`,
  `using_item`), and position checks (`npc_distance`, `biome`, `dimension`, a wait's `abandon_radius`)
  stayed stuck where the player died. Conversations now always read the live player. Counters fed by
  statistics or events (blocks broken, kills, damage dealt) were never affected. Dying still doesn't count as walking away:
  a player who respawns outside a wait's `abandon_radius` keeps the wait, and the radius only applies again
  once they have been back inside it. That mark is saved with a parked conversation, so a relog or restart
  after dying far away doesn't end the step either.
- **Speech bubbles and in_world dialogs are no longer fogged on Fabric.** Underwater, in lava or powder snow,
  or under blindness, their text and items were tinted by the fog while their panels were not (NeoForge was
  unaffected). Needs VectorLib 0.2.4.
- **See-through speech bubbles and in_world dialogs show through walls in every weather.** They only did in
  clear weather with clouds on; in rain or snow, with clouds turned off, in the Nether and End, or near the
  world border they hid behind walls like normal ones, on both loaders. Needs VectorLib 0.2.4.
- **A removed local dialog override no longer leaves its problems behind.** When a world or config dialog
  overriding a datapack dialog of the same id was deleted or broke, `/npcs_ld dialogs` kept listing the
  deleted file's problems (or showed none, if it had none) for the datapack dialog that took over, until the
  next `/reload`. The datapack dialog's own problems now come back with it.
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
- **Spell Engine: `spell_engine:bind_spell`, a spells-bound wait condition.** Fed by Spell Engine's new
  `SPELL_BOUND` event (1.10.7+), it counts spells bound at the Spell Binding Table from the moment the
  wait arms — any spell, a picked set, or anything from one `pool` (with an `@spell_pools` picker in the
  editor), and `complete: true` counts only a bind that fills its pool, so "finish your book" is one
  condition. Spells gained any other way (the level-up choice screen, an add-spells action) never count.
  On a Spell Engine older than 1.10.7 the type stays unregistered instead of silently never passing.
  The README's spell-binding tutorial now uses it in place of the poll-based *spells known (count)*.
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
  colors, padding, tail, world scale and height); bubbles can override the style per node, and each has a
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
