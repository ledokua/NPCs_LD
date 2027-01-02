# NPCs_LD

NPCs with node-graph dialogs for Minecraft **1.21.1** (Fabric and NeoForge). Everything is authored
in-game: a full-screen dialog graph editor, an NPC appearance editor with a live preview, a pose editor,
equipment, and one-file NPC presets. Built on VectorLib for the vector UI — bundled inside the jar,
nothing extra to install.

> Minecraft 1.21.1 · Java 21 · Fabric (needs [Fabric API](https://modrinth.com/mod/fabric-api)) or
> NeoForge. The mod goes on the server **and** on every client. All editing requires operator level 2;
> players who only talk to NPCs need no permissions.

## Contents

[Getting started](#getting-started) · [The dialog editor](#the-dialog-editor) · [Node types](#node-types) ·
[How a line is presented](#how-a-line-is-presented) · [Free-walk quests](#free-walk-quests-pinned--wait-for) ·
[Conditions](#conditions) · [Actions](#actions) ·
[Placeholders](#placeholders) · [Text formatting](#text-formatting) · [Idle loops](#idle-loops-speech-bubbles) · [Quests](#quests) · [Reputation](#reputation) · [The quest journal](#the-quest-journal) · [The NPC editor](#the-npc-editor) ·
[Styles](#styles--one-file-dialogs-and-bubbles) · [Style editor](#the-in-game-style-editor) · [Presets](#npc-presets--one-file-everything) ·
[Datapacks & resource packs](#datapacks--resource-packs) · [Commands](#commands) ·
[File locations](#file-locations) · [Addon API](#addon-api) · [Compatibility](#compatibility) ·
[License](#license--credits)

## Getting started

1. Install NPCs_LD for your loader from [Modrinth](https://modrinth.com/mod/npcs-ld) — plus
   [Fabric API](https://modrinth.com/mod/fabric-api) on Fabric. VectorLib is bundled in both jars.
2. `/npcs_ld npc spawn Bob` — spawns an NPC.
3. **Crouch + right-click** the NPC (or right-click it with the config wand) — the dialog editor opens.
4. Wire `Entry → Dialog`, write some text, **Ctrl+S**, save as `world:bob` — right-click the NPC to talk.

Prefer to read a finished one first? Drop [`docs/examples/datapack`](docs/examples/datapack) into your
world's `datapacks/` folder, `/reload`, then
`/npcs_ld npc spawn preset npcs_ld_example:guide`. See [Datapacks & resource packs](#datapacks--resource-packs).

## The dialog editor

A conversation is a graph. The **Entry** box's wires say where it may start; route them through
Condition/Gate nodes for conditional starts, and among the passing candidates the Dialog with the highest
`priority` wins.

- **Groups** get their ports from Input/Output pins on the side rails (⊕ adds one, or drop a wire on ⊕).
  Flow pins carry the conversation, value pins carry booleans across the group boundary.
- The **≡ menu** holds undo/redo, Save / Save as / Load, the **NPC preset** export, settings (wire style:
  curves / direct / 2D; colored wires; snap-to-grid with apply-to-existing) and the **Keys** reference —
  press **Keys** for every mouse and keyboard binding.
- **Wires are colored by branch** (a toggle in settings, on by default): the path from Entry starts
  plain white, and wherever a node fans out, its first wire keeps the color it arrived with while every
  further wire starts the next palette color — which its whole continuation then inherits, so each
  branch reads as one thread you can follow across the canvas. Colors are assigned walking the graph
  from Entry in wire-creation order and cycle through eight hues, so a graph always paints the same
  until you rewire it. Purely visual and per-client: nothing is stored in the dialog file. Entry wires
  and the amber boolean value wires keep their own colors.
- Single click selects; **double-click opens** a node's editor (for a group, it opens the group).
- **The clipboard carries across dialogs**: copy or cut nodes (groups with everything inside them
  included), load another dialog, and Ctrl+V pastes them under the cursor — hand-picked node ids
  survive when they're free in the target. Ctrl+D duplicates next to the original.
- Every text is written in [Markdown](#text-formatting) (`**bold**`, `{#ff8800}color{/}`, `# headings`), with a
  rich text editor behind ✎. Its toolbar toggles bold, italic, underline, strikethrough and obfuscated on the
  selection (taking a style off just the selected words when it is already on), its color button opens a
  color picker with the vanilla chat colors and your recent ones, and for dialog lines and bubbles the
  **Aa ▾** menu makes lines headings or subtext and sizes the selection with a slider. Its
  **{PH}** button inserts [placeholders](#placeholders) — items, images, key bindings and translation keys through
  their pickers — and its preview shows them resolved the way you would see them: your name for `{player}`,
  the edited NPC's for `{npc}`, real item icons, your own key bindings, the server's text for `{t:}` keys.
  For a line, an option or a speech bubble the preview is the real styled panel — the line with its speaker and
  options as the graph wires them, the option inside the line that offers it, the bubble with its tail — laid
  out at the style's width and only scaled down to fit, so it wraps exactly as players will see it. A style
  dropdown beside it tries other styles without changing the node, and **▶ preview** shows the line over the
  world at its true size and place, typewriter and sounds included, until you go back to the text.
- Pickers (sounds, blocks, entity types, items, translation keys…) always hold every entry: the search
  narrows the list, but you can scroll through all of it. Where an entry has a display name it sits on the
  left with the id dimmed on the right (the translation key picker shows each key with its text beside it),
  and the search matches both.
- Broken graphs still load. Problems show as badges on the offending nodes and in the Problems list;
  errors block saving, warnings do not.

Dialogs are JSON (every key and default is listed in [`docs/FORMAT.md`](docs/FORMAT.md)). Bundled ones come from datapacks (`data/<ns>/npc_dialogs/`); yours are written to the
world (`world:` ids) or the instance config (`config:` ids). When hand-writing, node/condition/action
`type` ids must be namespaced — `npcs_ld:flag`, not `flag` (a bare name resolves to `minecraft:` and
fails). Local files (world and config folders) are parsed leniently — comments and trailing commas are
fine — while datapack files go through vanilla's strict JSON parser.

### Node types

| Node | Ports | What it does |
|---|---|---|
| **Dialog** | `in`, `options`, `next` | A line the NPC says. Carries the speaker, style, presentation, entry priority and auto-continue. |
| **Option** | `in`, `next` | A player choice, attached to a Dialog's `options` port. Offered top-to-bottom by canvas position. |
| **Condition** | `in`, `true`, `false`, `value` | Branches on a [condition](#conditions), or feeds its result out as a boolean. |
| **Gate** | `in`, `inputs`, `true`, `false`, `value` | Combines booleans: `and` / `or` / `xor` / `not`. |
| **Action** | `in`, `next` | A titled, reorderable list of [actions](#actions); all of them run. |
| **Wait** | `in`, `next` | Pauses the conversation (ticks / seconds / minutes / hours / days). |
| **Wait For** | `in`, `success`, `timeout` | Parks the conversation until a [condition](#conditions) passes — or a timeout runs out. The heart of [free-walk quests](#free-walk-quests-pinned--wait-for). |
| **Random** | `in`, `out1…outN` | Picks one wired output at random, by weight. |
| **Split** | `in`, `out1…outN` | Runs **every** wired exit, top to bottom. |
| **Merge** | `in1…inN`, `next` | A junction: many wires arrive, one leaves. |
| **Quest** | `in`, `next`, `advanced`, `locked`, `failed` | Gives a [quest](#quests); also its first step. |
| **Quest step** | `in`, `next`, `advanced` | The next thing to do in a quest. |
| **Quest end** | `in`, `next`, `not_ready` | One of the quest's endings. The reward goes behind `next`. |
| **Quest fails** | `in`, `next` | Fails the quest. |
| **Bubble** | `in`, `visible`, `next` | A speech bubble above the NPC's head — see [idle loops](#idle-loops-speech-bubbles). |
| **Passive Entry** | `next` | Where the NPC's idle loop starts. |
| **Group** | from its pins | A nested sub-graph. |
| **Input / Output** | — | A group's pins, on its side rails. |
| **Note** | — | An editor-only sticky. Never runs. |

Random, Split and Merge always show one spare **⊕** port; wire it and a new slot appears, unwire the last
one and it goes away again.

#### Split and Merge

**Split** runs *every* wired exit, so a row of Action nodes fires in one go. The branches share one
conversation, so only the first to show a line or start a wait keeps it — the rest still run their actions.
That makes Split a good fit for several Actions and a poor one for two Dialogs; the validator warns about
the second case.

**Merge** is the mirror: many wires arrive on `in1…inN` and leave through one `next`. It adds no capability
— flow inputs already accept several wires — it is there so a graph where a dozen paths converge stays
readable, each wire landing on its own dot instead of piling onto one. Hand-written edges into a Merge must
target `in1`, `in2`, … — it is the one node with no plain `in` port.

### How a line is presented

A dialog's **presentation** decides whether the player is held in place — not whether the line has options:

| presentation | the player | answering it |
|---|---|---|
| `screen` | held still, cursor free | click a row, `1`–`9`, or Enter |
| `world_anchored` | held still, cursor free | same |
| `in_world` | **keeps walking** | click (either button) the billboard where you are pointing; Enter continues, Esc leaves |
| `pinned` | **keeps walking** | by `auto_continue` or a **Wait For** node; over an open screen, a line that continues by itself also takes a left click (finish typing, then continue) |

`in_world` deliberately leaves the number keys **and Space** alone — Space is jump, and the point of the
mode is that you can still move. Walk far enough from the NPC and the conversation closes itself. A line
with no NPC to hang on (one opened by command) falls back to `screen` and holds you still like one.

`pinned` hovers at a fixed spot on the HUD (the bundled `npcs_ld:pinned` style puts it mid-right) and
**draws on top of other screens** — the crafting table, the inventory, a quest book all open underneath it
while the instruction stays visible. The one exception is the **pause menu**: Esc means "step away from
the game", so there the overlay dims underneath it like the rest of the HUD instead of covering the
buttons — and it stays underneath everything Esc leads to (settings, controls, resource packs) until
you are back in the game. Keys all go to the game, so a pinned line must carry `auto_continue` or lead
into a Wait For; the validator reminds you. While a screen is open (the Hub, a quest book), a line
**with** `auto_continue` (one meant to be read, not acted on) also takes the **left click**, like a game
tutorial: the first click finishes the typing, the next moves on at once instead of waiting out the timer,
and the screen doesn't get that click. So give such reading lines a generous timer, 30 seconds
(`auto_continue: 600`), and let players click through. In the world clicks always stay the player's — pinned
lines also run free-walk quests — and lines that lead into a Wait For never take clicks: the player needs
them for the task. There is no leash and no close button
either: if walking out should end it, set the Wait For's *abandon radius* below. A player who finds the
panel in the way can tuck it away with the **hide/show pinned dialog** key (unbound by default — bind it
in Controls under "NPCs LD"): purely cosmetic, the conversation keeps running underneath, and the panel
shows itself again the moment a new line arrives.

A Dialog node can also **continue by itself** after N ticks (`auto_continue`, 20 ticks = 1s). The count
starts once the text has finished typing, and only runs while there is no option the player could pick —
which is what stops an option-less narration line in `screen` mode being a dead end.

Blocking dialogs (`screen` / `world_anchored`) carry a **History** button in the top-right corner: a
scrollable log of the conversation so far — every line the NPC said and every answer the player picked —
kept per conversation, up to the last 100 lines. Esc or a click closes the log, not the dialog.

### Free-walk quests (pinned + Wait For)

The two combine into "go do X, I'll wait", and the step shape is just a straight line:
`pinned line → Wait For → success → next pinned line → …`. A pinned line **without auto-continue** hands
the flow straight on in the same walk (it cannot be clicked, so there is nothing to wait for) — the Wait
For behind it is armed the instant the line appears. Do the step while the text is still typing and it
counts; the next line replaces the half-typed one at once. Give a pinned line `auto_continue` only to pace
*line after line* (an intro in two parts), never before a wait — and only one line can show per walk, which
the validator reminds you about.

- **Wait For** holds a list of conditions and polls them every few ticks, server-side. Passing leaves
  through `success`, running out of `timeout_ticks` (0 = wait forever) through `timeout`. Only players
  actually parked in one are ticked, so idle NPCs cost nothing. In JSON its fields are `conditions` (a
  list) with `mode` `all`/`any`, `timeout_ticks`, `abandon_radius`, `show_progress` and `progress_label`
  (defaults in [`docs/FORMAT.md`](docs/FORMAT.md)); the old singular `condition` key still loads.
- A condition that is **already true when the flow arrives** passes straight through (unless this walk just
  showed a line — then the parked wait's first poll, a few ticks later, catches it), so linear wirings
  don't miss early completions either.
- Its **abandon radius** (blocks from where the conversation started, 0 = off) quietly closes the
  session of a player who wandered off mid-quest — an opt-in safety net for pinned overlays, which have
  no close button. Dying doesn't count as wandering off: after a respawn the check stays quiet until the
  player is back inside the radius, even across a relog or restart. It and `timeout_ticks` both **default to off**: a quest step must survive however long
  the player takes and however far the errand leads, so a wait that can end the conversation on its own is
  something you turn on deliberately (and the validator reminds you to wire `timeout` when you do). For a custom "hey, come back!" branch instead, poll the **distance to the NPC** condition
  yourself (a `min`/`max` band: "within 8", "beyond 10", or both).
- **A parked wait survives logging out — and server restarts.** The conversation is put away when the
  player disconnects (or the server stops) and picked back up the moment they rejoin: the pinned line
  reappears, the wait re-arms, and a counting step resumes at its "3 / 5" rather than zero. Time spent
  offline does not count against `timeout_ticks`. Only a conversation *parked in a wait* is kept — one
  quit mid-line simply starts over on the next click, routed by your entry conditions as usual. If the
  dialog was edited meanwhile and the wait node no longer exists, the record is quietly dropped. Admins
  can do the same by hand: `/npcs_ld dialog pause`, `continue` and `end` (see [Commands](#commands)).
- **Side conversations don't kill the quest either.** Clicking a *different* NPC mid-wait parks the
  quest step the same way and brings it back the moment that conversation ends — finished, Esc'd or
  walked away from, the pinned line and its wait return on the next tick. Detours nest (the shopkeeper
  can have a wait of their own; up to 8 parked at once, oldest dropped) and unwind newest-first, on
  rejoin too. Starting the *same* dialog fresh instead supersedes its parked copy, so a stale step can
  never come back later and hand out its rewards twice.
- **Right-clicking the NPC again while a Wait For is parked does not restart the dialog** — it raises the
  **talked to the NPC again** condition instead. That is the "come back and talk to me" step: wait for it,
  then continue with a normal `screen` line and the conversation locks the player again. Clicking the NPC
  when the conversation is *not* parked keeps the old behavior (starts over).
- The conditions built for these steps: **screen / menu open** (any container screen, or one menu id —
  `minecraft:crafting` is the crafting table), **using item** (holding right-click: drawing a bow, blocking,
  eating; optionally a specific item/`#tag` held for at least N ticks), **talked to the NPC again**,
  **distance to the NPC**, and the counting trio **broke blocks** / **killed entities** / **used items** —
  an id or a `#tag` (`#minecraft:logs`, `#minecraft:skeletons`) plus an amount, read from the vanilla statistics. In a
  Wait For they count **from the moment the wait starts** ("now break 5 logs"); in a plain Condition node
  they check the lifetime total ("has ever mined stone"). Creative-mode breaks don't increment the block
  statistic. Plus everything that already existed (*item in inventory* covers "craft a pickaxe").

- **Show progress** (a toggle on the Wait For node, off by default) draws a live progress row under the
  player's dialog while the wait runs — an optional label ("Zombies slain"), a thin bar, and "3 / 5"
  updating as they get there. It works with any counting condition (broke blocks, killed entities, used
  items, dealt damage, spells cast, items bought); conditions with nothing to count show nothing. The row appears the
  moment the wait arms and vanishes with the next line.

The bundled dialog **`npcs_ld:tutorial_pickaxe`** is a complete worked example — an NPC that teaches
crafting a wooden pickaxe: a `block_broken` wait (punch a log, `#minecraft:logs`), a `menu_open` wait, an
`item` wait, a `talked_again` wait, and one shared timeout ending. Point any NPC at it
(`/npcs_ld npc set <npc> dialog npcs_ld:tutorial_pickaxe`) or open it in the editor to read.

#### Client-reported conditions and keys

Some steps are invisible to the server: pressing a keybind, opening your *own* inventory (no packet is ever
sent for it), or another mod's screens. Three conditions cover them — **key pressed / held (client)**,
**screen open (client)** and **screen part shown (client)**. Inside a Wait For, the condition is shipped to that player's client, watched
there every frame (other screens open included), and reported back with a single packet the moment it
passes; anywhere else these conditions are always false, and the validator warns.

- **key** names a *key mapping*, not a physical key: `key.inventory`, `key.jump`, another mod's
  `key.zoomify.zoom`. It is checked against whatever that mapping is **bound to on each player's client**,
  so remapped keys just work. `held_ticks` 1 is a press; 20 is "hold it a full second" (hold `C` to zoom,
  hold RMB… though bow-drawing is better served by the server-side *using item* condition). The editor's
  picker lists every mapping on your client — vanilla and modded — with its current binding.
- **screen open** takes a registered alias (`inventory`; with the compat mods installed also
  `ftbquests:book` and `puffish_skills:screen`), a screen class name, or nothing for "any screen at all".
- **screen part shown** takes a part another mod named on its VectorLib screen, such as
  `eden_ld:hub/page/mail` — the mail page, which shows once the player has opened the Mail tab. It checks
  the result, not the click, so it passes however the player got there.
- Because the client is the one reporting, treat these as tutorial glue, not anti-cheat: a player skipping
  their own tutorial only cheats themselves. Don't gate rare rewards on them.

**Pointing at a screen part.** A Dialog line can **highlight** a part of the open screen — the rest dims and
the part glows — while it shows: "these are the Hub's pages", then "open your mail" with the Mail tab lit and
a Wait For on *screen part shown* for the mail page. Use it on pinned lines, which leave the screen visible,
and pick a pinned style that sits clear of what you point at. Parts are named by the mod that draws the
screen (Eden_LD names every part of its Hub); the editor's picker lists them, and nothing is drawn while
the part isn't on screen.

Dialog text (options and speaker too) can show a player's actual binding with the
**`{key:key.inventory}`** placeholder — it renders as "E" (or whatever they bound) on each client, unlike
the server-side `{player}` placeholders, which is why it uses the mapping name rather than a letter.
Combined: `Press {key:key.inventory} to open your inventory.` stays correct for everyone.

Dialog text can also show **items inline**: `{item:minecraft:diamond_sword}` draws the item's icon right in
the sentence, sized to the line like a small hotbar slot, and `{item:minecraft:carrot|x12}` adds a count
after it. Hovering the icon in a dialog shows the item's usual tooltip, so modded items with unfamiliar
art explain themselves. It works in lines, options, speech bubbles and the history log; in a `message`
action (chat, action bar, title), whose vanilla renderer cannot draw icons, it becomes the item's
hoverable `[Name]` instead. An id that names no item stays as written, and the editor warns about it — as
it does about arguments it doesn't recognize. Arguments go after `|` in any order; sizes and positions like
`|64x64|center` turn it into a big block on a line of its own, described below, and `|light12` sets how brightly
it is lit in speech bubbles and in-world dialogs (see [Styles](#styles--one-file-dialogs-and-bubbles)).
An item tag works as well: `{item:#minecraft:logs}` shows the tag's items in turn, one a second, the way
recipe viewers show tags, with the tag named under each item's tooltip; in chat it becomes the tag's name with
its items listed on hover. The item picker behind the text editor's **{PH}** button offers tags when you type
`#`.

Pictures go inline the same way: `{image:minecraft:item/diamond_sword}` draws a texture in the line at line
height, as wide as its proportions make it (a 2:1 picture is two icons wide, up to 128 pixels). The id is the
texture's path, and `textures/` and `.png` can be left out, so `minecraft:textures/item/diamond_sword.png` works
too. Any PNG a resource pack has will do, animated textures play, and in a see-through bubble the picture shows
through walls along with the text. Pictures come from each player's own resource packs, so a custom one needs a
pack every player has; where it's missing, the placeholder shows as written. Chat, action bar and title messages
can't draw pictures, and the editor warns about one there. The **{PH}** button's image picker lists every
texture and previews the one under the mouse.

`{player_head}` puts the reader's own face in the line, like a small picture: the face from their skin with its
hat layer on top, as `Welcome back, {player_head} {player}!`. Each client draws its own player's head, so in a
speech bubble that several players look at, every one of them sees their own face — just as each reads their own
name for `{player}`. A skin that is still loading shows the default one for a moment and then switches by itself.
It works in lines, options, speaker names, speech bubbles, progress labels and the history log; chat, action bar
and title messages can't draw it, so there it shows as written and the editor warns. A head takes a size and a
position like a picture does, but no count or light level.

`{npc_head}` is its counterpart for the NPC who is talking: `{npc_head} {npc} nods.` draws that NPC's face,
written and sized exactly like `{player_head}` (`{npc_head|32x32|left}`), but everyone looking sees the same face.
In a conversation it is the conversation's NPC — in the line, the options, the speaker name, progress labels and
the history log, which keeps the face even after the NPC is out of range — and in a speech bubble it is the NPC
the bubble floats over. The face comes from the NPC's skin setting, also for an NPC shown as a mob, and a player
or URL skin that is still loading switches in by itself. A dialog opened by command with no NPC, or one whose NPC
isn't loaded on your client, shows the default skin's face. In the editor, the text previews use the NPC you are
editing.

Give a picture or an item a size or a position and it becomes a **block** on a line of its own, the way quest
books show pictures: `Here is the enchanting table: {image:minecraft:block/enchanting_table_top|64x64}` draws a
64×64 picture below the sentence, centered, and whatever follows carries on underneath — the line breaks are
added for you. A size is written `64x64`, width by height in the text's own pixels (a bigger text scale makes
the block bigger too), and the position is `left`, `center` (the default), `right`, or `fit` to stretch it
across the text's full width with its proportions kept. Without a size a picture keeps its own and an item is a
hotbar slot big, as is a head (`{player_head|left}`, `{npc_head|left}`); anything wider than the text shrinks to fit. `{item:minecraft:emerald|x5|32x32|left}` shows the
count at the block's corner. Blocks work in dialog lines, speech bubbles and the history log, and the typewriter
reaches one like a single letter. Options, speaker names and progress labels are a single line, so there a
block is drawn inline at line height, and the editor warns about it.

There is also a **close open screen** action: it shuts whatever screen the player has open (the quest book
an earlier action opened, the skills screen, a crafting table) the way Esc would — the only way to close
screens that have no server-side handle, like FTB's book or Puffish's skills screen.

A complete spell-binding tutorial (Spell Engine) is three waits: *menu open* on the binding table's menu
(pick it from the `@menus` list with Spell Engine installed) → *spells bound* for "now bind one more
spell" — the Spell Binding Table itself reports the bind the moment the spell is written, so it works for
veterans with full books too (Spell Engine 1.10.7+; on older builds, *spells known (count)* is the
poll-based stand-in) → *talked to the NPC again* for the walk back.

### Conditions

Used by Condition nodes, by option gating, and by a Bubble's `visible` input.

| Condition | Checks |
|---|---|
| flag | a per-player dialog flag: set, equals, or a numeric compare — values are always strings (`"5"`, never `5`), and `not_equals` is true for a flag that was never set |
| item in inventory | an item or `#tag`, with optional data-component matching — `match_data` compares the whole component patch for equality, so a damaged or enchanted stack won't match a plain one |
| equipment / held item | what the player is wearing or holding |
| advancement | whether an advancement is granted |
| player health % | health as a percentage |
| xp level | experience level |
| permission level | operator level |
| time of day | the world time window |
| weather | clear / rain / thunder — `rain` is also true during a thunderstorm; `clear` means not raining |
| biome | the player's biome |
| dimension | the player's dimension |
| scoreboard value | a scoreboard objective within a band (a missing score counts as 0) |
| attribute value | any registered attribute (`minecraft:generic.max_health`, Spell Power's, …) within a `min`/`max` band |
| is talking to NPC | whether the player has a conversation open — *this* NPC or *any* |
| screen / menu open | a container screen is open — any, or one menu id (`minecraft:crafting`, …) |
| using item | actively using an item (holding RMB) — any or one item/`#tag`, for at least N ticks |
| talked to the NPC again | the player re-clicked the conversation's NPC (a click just before the Wait For arms counts too) |
| distance to the NPC | blocks to the NPC (or the conversation's start), as a `min`/`max` band |
| broke blocks | N of a block or `#tag`, from vanilla stats — since the wait started, or lifetime elsewhere |
| killed entities | N of an entity type or `#tag`, from vanilla stats — since the wait started, or lifetime elsewhere |
| used items | N uses of an item or `#tag` (eaten, drunk, right-click used), from vanilla stats — since the wait started, or lifetime elsewhere |
| dealt damage | N HP of damage (after armor) to anything, an entity type/`#tag`, or `minecraft:player` — **Wait For only**, counted from when the wait starts |
| key pressed / held (client) | a key mapping's bound key is pressed or held — [client-reported](#client-reported-conditions-and-keys), Wait For only |
| screen open (client) | a screen is open on the client — any, an alias, or a class — [client-reported](#client-reported-conditions-and-keys), Wait For only |
| screen part shown (client) | a named part of a VectorLib screen is visible (e.g. a Hub page) — [client-reported](#client-reported-conditions-and-keys), Wait For only |

Several wires into one boolean input are **ANDed** — every one must pass. For "any of these", wire them
into a **Gate** set to `or` and run its single output on.

### Actions

| Action | Does |
|---|---|
| give item / clear item | with full data components; clear can destroy the removed items (like `/clear`) or drop them at the player's feet — `take item` is the old name and still loads. Give (and Trinkets' give) needs a concrete item — the two places an item field does **not** take a `#tag`, since "give one of `#logs`" has no defined answer |
| message | chat, action bar or title, rich text |
| flag | per-player flags: set, clear, add, subtract |
| run command | as the NPC, as the player, or as the server |
| play sound | searchable id picker; at the NPC or the player, to everyone or just the player |
| set npc pose | a preset or one of your saved poses |
| teleport | move the player |
| give/take xp | experience |
| heal / damage % | heal or hurt the player by a percent of max or current HP — damage lands as magic (armor doesn't dilute it) and 100% of current HP kills |
| advancement | grant or revoke |
| open dialog / close dialog | jump to another dialog, or end the conversation |
| close open screen | shut whatever screen the player has open (quest book, skills screen, crafting table) — never the dialog itself |

### Placeholders

Resolved server-side in dialog text, option text, speaker names and `run command` actions:

| Placeholder | Meaning |
|---|---|
| `{player}` | the interacting player's name |
| `{player_uuid}` | the player's UUID |
| `{npc}` | the NPC's display name |
| `{npc_uuid}` | the NPC's UUID |
| `{x}` `{y}` `{z}` | the player's block position |
| `{t:some.lang.key}` | a **translation key** — everyone reads their own language (details below) |

Example: `Hello {player}!` · `/give {player} emerald` · `/tp {player} {x} 100 {z}` ·
`{t:mypack.dialog.blacksmith.greeting}`. In the text editor, the **{PH}** button lists every placeholder the
text you're editing supports; its translation key entry opens a picker of every key with its text beside it —
the server's own npc_lang keys first (marked with a gold dot, shown in your language as players get them),
then the ones your client's resource packs know.

`{t:...}` keys resolve in layers, tried in order:

1. **The server's local folder** — plain lang JSON at `config/npcs_ld/lang/<locale>.json`. No datapack
   needed; re-read by `/npcs_ld dialogs reload`.
2. **Datapack tables** — the same JSON shape at `data/<ns>/npc_lang/<locale>.json`, any namespace, merged.
3. A key the server doesn't know is sent on to the player's client, so a **client resource pack's** lang
   files still resolve it; when neither side knows it, the line shows `{t:the.key}` as written.

For layers 1–2 the server picks the entry matching each player's *own client language* (falling back to
`en_us`) and bakes the text into the line — **players need no resource pack, no mod-side files, nothing**;
the same idea as FTB Quests' server-held quest translations. It works in a Wait For's progress label too,
and values keep the full toolbox: [Markdown formatting](#text-formatting) and `{player}` / `{npc}`-style
placeholders resolve *inside* the translated text, so one key can hold a whole styled line. A client resource
pack's value is read as Markdown too, but its placeholders stay as written, since the server never sees that
text. In `run command` strings (which cannot carry components) the server-side layers apply and then the
server's own language, with the formatting stripped.

**Extracting typed text** (FTB-style, but explicit): every text field in the editor — dialog line, option,
bubble — has a **⇢ extract to lang key** button. Write your line normally (`Hi, I am {npc}!`), press it,
and the text lands in `config/npcs_ld/lang/en_us.json` under a key made from the dialog and node ids while
the field becomes `{t:that.key}`. Then copy `en_us.json` to `uk_ua.json` (etc.) and translate the values —
placeholders and formatting included (`Привіт, я {#ff8800}**{npc}**{/}!`). Save the dialog afterwards as usual.

The bundled farmer example (`npcs_ld:example_farmer`) ships `npc_lang` tables in English and Ukrainian —
switch your client language and talk to him.

### Text formatting

Every text players read is written in Markdown, the flavor Discord uses, because it maps straight onto
Minecraft's own text styles: dialog lines and speaker names, options, speech bubbles, message actions (chat,
action bar and title), NPC names, Wait For progress labels, and the values behind `{t:}` translation keys,
whether the server's npc_lang tables or a client resource pack answers them.

| Write | Shows |
|---|---|
| `**bold**` · `*italic*` · `***bold italic***` | bold, italic, both |
| `__underline__` · `~~strike~~` · `\|\|secret\|\|` | underlined, struck through, obfuscated (the shifting "magic" letters) |
| `{#ff8800}text{/}` | colored text: six hex digits, any case |
| `{size:1.5}text{/}` | text at 1.5 times its size, from 0.5 to 4 |
| `# ` · `## ` · `### ` at the start of a line | a large, medium or small heading for the rest of that line |
| `-# ` at the start of a line | subtext: smaller and in a muted color |

A marker has to touch the text it wraps, so `** not bold**` stays as typed, and a marker nobody closes shows
as written. A single underscore never styles anything (`snake_case` and `x_x` are safe), but a single star does:
on Discord and here `2*3 and 4*5` turns `3 and 4` italic, so write `\*` for a literal star. Backslash escapes
also cover `\_`, `\~`, `\|`, `\{`, `\#` and `\\`. Color and size spans nest with each other and with the
Markdown styles; `{/}` closes whichever span was opened last, and a span may run across several lines while the
Markdown markers pair only within one. Other `{placeholders}` are never read as Markdown inside, a name
filled into `{player}` can't style the line, and `\{player}` shows `{player}` without filling it in. Lists,
links, code and quotes aren't part of it and stay plain text. Vanilla's old `§` formatting codes are dropped when
a text is read, the `§` together with the character after it, so they never style anything. The validator warns about a span that is never
closed, a `{/}` that closes nothing, a malformed color or size, and a size outside 0.5 to 4.

A heading is `#` at twice the size, `##` at one and a half times, `###` at one and a quarter, and `-#`
subtext at three quarters: steps chosen so the pixel font stays as crisp as the GUI scale allows. Headings
aren't bold by themselves (write `# **Title**`), a `{size:}` span inside one sets that part's size, and
subtext takes an explicit color over its muted one. Sizes apply where text wraps: dialog lines, speech bubbles,
the history log and the editor's previews, where a sized line grows taller rather than overlapping its
neighbors. Options, speaker names and progress labels are single lines, and chat, the action bar, titles and
NPC name tags are drawn by vanilla, so there the text keeps its normal size and color, and the validator
says so.

In hand-written JSON a text field is simply a Markdown string, `"text": "Hi, I am {#ff8800}**Bram**{/}"`, and
the editor saves texts the same way. Anything Markdown can't say — a vanilla translation with arguments, click
or hover events, another font — is still written as a JSON text component object, and such objects load as
before; inside one, strings are plain text.

## Idle loops (speech bubbles)

Drop a **Passive Entry** node into the NPC's dialog and wire it to a chain of **Bubble** nodes. The NPC
walks that chain on its own — no player, no conversation — and the lines appear as speech bubbles above its
head. `Passive Entry → Bubble → Wait 30s` mutters something every half minute; running off the last wire
restarts after the passive entry's *restart delay*, so a chain that loops through a Wait never reaches it.

- A bubble takes a **duration** (derived from the text length by default), a **range**, an optional
  **style**, and a **show through walls** checkbox — off by default, so a wall hides it like anything else.
- The `visible` input is tested **per nearby player**, so a line can be meant for one of them only.
- **The loop runs once per listener, each at their own pace.** A bubble someone cannot see costs them no
  time and swallows the Wait after it, so they never sit through a hole where another player's line was.
- Conditions are evaluated **for that listener** — an *is talking to NPC* condition through a NOT gate
  hushes the loop for whoever is already mid-conversation. Actions are skipped, since each would otherwise
  fire once per listener.
- The conversation and the idle loop live in the same file: a Passive Entry node is what makes an NPC idle.

Bubbles also work inside a conversation as an aside: the bubble pops up and the flow continues at once.

## Quests

A quest is made of nodes in dialogs, so everything a dialog can do is at hand: right-click the graph ▸
**Quest** ▸ **Insert a ready quest…**, choose what it is about, and a whole quest stands there, offer,
reminder and reward included. Change the words and the objectives and save. You can keep your own templates
the same way: select nodes ▸ **Quest** ▸ **Save selection as a template…**.

- **Steps.** The *Quest* node is step 1, every *Quest step* another. A step has objectives: bring items, defeat
  mobs (how, where, from how far, at what time), reach a place, hold it, hide something there, or any
  [condition](#conditions) that makes sense outside a conversation. All of them, any one, or one after
  another; an objective may be optional or stay hidden until it is done.
- **Going on by itself.** Wire `advanced` and the quest moves on the moment the step is done, wherever the
  player is. Leave it unwired and the player comes back to talk.
- **More than one ending.** Put a *Quest end* into the dialogs of several NPCs and the player decides who
  gets it. Each ending has its own reward and its own effect on [reputation](#reputation). What players are
  told beforehand is up to you: nothing, only the direction (▲/▼), or the numbers.
- **Rules.** Which quests come before, conditions for taking it, a time limit, failing on death, whether and
  when it can be repeated or tried again.
- **Choosing a side.** Of quests that cannot go together, taking one fails the other. The answer says so before
  the player gives it, there is no way back while the other side is held, and a completed one closes the other
  for good.

Nodes that name the same quest belong together, whichever dialog they are in. A player's progress is their
own; with
`share_kills` players near the killer are credited too (for *kill* objectives). Exact formats are in
[`docs/FORMAT.md`](docs/FORMAT.md).

**The overview** (`/npcs_ld quests editor`, or **≡ → Quests…** in the editor) shows everything together:

- **Quests** lists them by branch, with their steps, endings and problems. A click on a line goes to its node,
  **+ new quest…** starts one, and **try** puts you into a step.
- **Map** shows one branch at a time, as players see it. Drag from one quest to another and the other opens
  after it; right-click a quest for more. A quest belongs to the branch of the NPC it is taken from, unless
  you give it a branch of your own.
- **Reputation** makes and edits reputations.
- **Settings** switches every part on or off for the whole server: quests or reputation altogether, each rule,
  and what players are shown. The same is `/npcs_ld quests settings`. What players have done is kept while
  something is off.

Nothing of this is needed: an NPC without quests, and a server without any, work as they always did.

## Reputation

A reputation is how an NPC, or a whole group of them, regards each player: a number with named levels, from
hostile to honored unless you name your own. Give an NPC one in its own panel in the NPC editor; those that
share one are a group, and one without any has no opinion.

A **tie** passes a share of every gain on to another reputation. Above zero that is a friend; below zero a
rival, offended by what you do for the other. That is all it takes for a quest handed to one NPC to cost
regard with another.

Reputation is changed by a quest's endings, by the **reputation** action and by commands. The **reputation**
condition reads it, so that a level can open a line, a quest or a shop. An NPC's **visible when** goes
further: only players who meet its conditions see it at all.

## The quest journal

The [quests](#quests) you make in dialogs appear here by themselves, and mods that bring quests of their own
can show them too (see [`API.md`](API.md)). On a server with neither, nothing below appears on anyone's screen
and the key does nothing.

`/npcs_ld journal` opens the journal, for every player, and so does a key of their choice: *Quest journal* under
Controls ▸ NPCs_LD, unbound at first like the mod's other keys. It shows quests by category on the left, those waiting for their reward first, and the chosen one in full
on the right — who gave it and how far away they are, what is left to do, the story, the rewards. Completed
and failed quests move to a tab of their own. A long list gets a search field. The same key or Esc closes it.

A quest that has been taken also stands in the **quest list** at the edge of the screen, with its counters and, once it
is done, the way back: a distance and an arrow. Three show at a time unless the player
sets another number; the last line says how many more wait in the journal. Untick **Show on the screen** in the journal, or click the eye beside a quest there, to take it off the list;
**Only this one** takes off all the others. A second key, *Hide / show the quest list*, does that with the whole list. The gear in the journal opens its settings with a live preview:
when the list shows (always, only for a while after something changes, or never), its side, height, size and background.
The list never takes clicks, keeps clear of the chat by saying less when there is little room, and steps aside for
dialogs, the open chat, other screens and F1. The choices are the player's own and live in `config/npcs_ld/journal.json`.

**The map** is there as soon as quests come after one another. On the left stand its branches, one for each
NPC who gives quests, with how many are done; the map shows the chosen one. Quests of other branches that lead
into it, or out of it, are faded cards, and a click on one goes over to its branch. The search finds a quest
in any branch, **Finished ones** hides what is done, and the map moves by dragging and zooms with the wheel.

**Reputation** lists the [reputations](#reputation) the player has met, with the level and what is missing to
the next one.

NPCs with business for the player wear a mark: a gold **!** for a quest to take, a green **?** when a reward is waiting,
a grey **?** while their quest is under way. A speech bubble hides the mark while it is up. The marks can be switched off
in the same settings.

## The NPC editor

The head button in the editor toolbar switches to the NPC editor (Esc goes back):

- **Name** ([Markdown](#text-formatting); name tags draw it at normal size) and name visibility.
- **Model**: the player model — or any living mob (skeleton, blaze, villager, …) rendered in the NPC's
  place, from a searchable list. Mob models animate themselves, follow the NPC's head and body rotation,
  wear its equipment and scale with it; the pose editor applies to the player model only.
- **Skin** (player model): bundled (steve, alex, …), a skin texture from a mod or resource pack
  (`my_pack:npc/baker` is `assets/my_pack/textures/npc/baker.png`), any player's skin by name, or a skin PNG URL.
- **Pose editor** — tabs for *Default* (named poses plus your saved ones), *Basic* (rotations), *Advanced*
  (+ pivot offsets) and *Custom* (+ scales); per-part visibility checkboxes and ✎ for exact values. Drag the
  preview to rotate, scroll to zoom. Poses save to `config/npcs_ld/poses/*.json`.
- **Equipment**: pick any stack from your inventory (items are copied, not taken) — or ∅ — then click an NPC
  slot. Any item fits any slot, and each slot can be hidden from rendering.
- **Special**: invulnerable, no gravity, silent, scale. Scale is the vanilla `minecraft:generic.scale`
  attribute, so the hitbox, eye height and name tag grow with the model.

Planned: attributes (health, movement speed), custom imported models with custom textures.

## Styles — one file, dialogs and bubbles

A style is a single JSON in a **resource pack** (not a datapack):

```
assets/<yourpack>/npc_styles/holo.json      →  style id  <yourpack>:holo
```

Every field has a default, so the smallest legal style is `{"panel": {"texture": "..."}}`. The same file
carries the dialog panel *and* the speech bubbles:

```json
{
  "panel":   { "texture": "yourpack:textures/styles/holo/panel.png", "insets": 8 },
  "width":   260,
  "name":    { "position": "above", "background": { "texture": "…/tab.png", "insets": 4 } },
  "text":    { "color": "#F0F0F0", "chars_per_tick": 2 },
  "options": {
    "layout": "attached",
    "texture":          { "texture": "…/button.png",          "texture_width": 32, "texture_height": 16, "insets": 4 },
    "hover_texture":    { "texture": "…/button_hover.png",    "texture_width": 32, "texture_height": 16, "insets": 4 },
    "disabled_texture": { "texture": "…/button_disabled.png", "texture_width": 32, "texture_height": 16, "insets": 4 },
    "hover_color": "#FFFFA0"
  },
  "placement": { "mode": "world_anchored" },
  "bubble": {
    "fill": "#CC0B2A38", "stroke": "#FF48CAE4", "corner_radius": 1,
    "max_width": 150, "padding_x": 7, "padding_y": 5,
    "text_color": "#FFCAF0F8", "tail_width": 8, "tail_height": 5,
    "world_scale": 0.02, "y_offset": 1.05
  }
}
```

Dialog panels are sized to the **window**, not to the GUI scale: `placement.scale` means "this big at
GUI scale 2 on a 1080p window", and the panel keeps that same fraction of the screen at any other GUI
scale or resolution. Unlike the hotbar, a dialog is prose to read — it shouldn't balloon over other
screens at GUI scale 3 or shrink into a stamp at 1. (`world_scale` for `in_world` is in blocks and
unaffected.)

Items drawn in the world — in speech bubbles and `in_world` dialogs — are shaded like their icon on screen
rather than by the world around them, and shown at a fixed brightness whatever the time of day or place:
`bubble.item_light` and `placement.item_light` set it as a light level from 0 to 15. The default, 8, is about
half as bright as on screen, and 15 matches the screen. One item can differ with `|light12` on its
placeholder, and the style editor has an item light slider for `in_world`.

A `progress` section styles the wait_for progress row (the *show progress* toggle on a Wait For node).
**Everything it doesn't set is inherited from the option rows** — their texture behind it, their
`text_color` and `text_shadow` for the label, their `hover_color` as the bar fill — so a style with no
`progress` section already matches itself. Set fields to break away:

```json
"progress": {
  "texture": { "texture": "…/chip.png", "texture_width": 32, "texture_height": 16, "insets": 4 },
  "row_background": true,
  "height": 18, "label_scale": 0.75, "label_color": "#FF2B1B0E", "label_shadow": false,
  "bar_height": 4, "bar_radius": 2, "track_color": "#505A4632", "fill_color": "#FF7A4A1E"
}
```

(`row_background: false` removes the chip entirely when no `texture` is set.) The style editor's preview
shows the row on every base, so you see it while placing and sizing.

Nine-slice panels are **one texture plus `insets`** — in texture pixels, either `[left, top, right, bottom]`
or a single number — not nine separate files; the regions are cut at load time. Textures are referenced by
full id, so they can live anywhere in your pack.

Five things in a style are nine-sliced, and they all take that same shape:

| Slot | Field | |
|---|---|---|
| Dialog panel | `panel` | the one required field in a style |
| Option buttons | `options.texture`, `options.hover_texture`, `options.disabled_texture` | optional |
| Speaker name tab | `name.background` | optional |
| Speech bubble | `bubble.panel` | optional; without it the bubble is a drawn rounded box |
| Progress row chip | `progress.texture` | optional; without it the option row texture is reused |

Hover and disabled both **fall back to `texture`**, and if you set none of the three the option rows draw as
plain colored text with nothing behind them — that is what the built-in `default` style does. `holo` and
`parchment` set all three at 32×16 with `insets: 4`.

Each slot also takes `edge_mode` / `center_mode` (`stretch` or `tile`), `border_scale` and `tint`.

### Higher-resolution textures

Any texture size works — UVs are normalized by `texture_width`/`texture_height`, so those two just have to
match the real image. Resolution never changes layout: a dialog is `width` GUI units wide (default 260)
whatever you feed it. What you get is detail, not size.

**Nine-slice slots** need one extra step. `insets` are in *texture* pixels, and the border is drawn
`insets × border_scale` GUI pixels thick — so scaling the image up without scaling `border_scale` down gives
you a panel that looks like it is made of picture frames:

| Texture | `insets` | `border_scale` | Border on screen |
|---|---|---|---|
| 48×48 | 8 | 1 (default) | 8 px |
| 96×96 (2×) | 16 | 0.5 | 8 px — same look, twice the detail |
| 192×192 (4×) | 32 | 0.25 | 8 px — same look, four times the detail |
| 192×192 (4×) | 32 | 1 ← forgotten | 32 px — far too chunky |

The rule is `border_scale = 1 / upscale`. Tiling (`edge_mode`/`center_mode`: `tile`) scales with it too, so a
tiled edge keeps its tile size on screen.

**Ornaments** (`decorations`) are not nine-sliced and need no `border_scale` — their source size and drawn
size are simply separate fields:

```json
{ "slot": "ornament", "anchor": "top_center", "texture": "yourpack:textures/styles/holo/ornament.png",
  "texture_width": 128, "texture_height": 128, "width": 32, "height": 32 }
```

Keep `width`/`height` in the image's aspect ratio or it stretches.

One caveat: canvas textures are sampled with **no blur and no mipmaps**, so a high-resolution image squeezed
into a small space stays crisp but can alias. It is most visible on `in_world` and `world_anchored`
canvases, which scale continuously with distance. Aim for a drawn size that is a clean fraction (½, ¼) of
the texture size.

Colors are `"#RRGGBB"` or `"#AARRGGBB"`. Presentation modes are `screen`, `world_anchored`, `in_world`,
`pinned` (see [How a line is presented](#how-a-line-is-presented)).

A bubble uses its node's style override if it has one, otherwise the NPC's dialog style. Give `bubble` a
`panel` to draw a nine-slice instead of the rounded box, or `"tail_height": 0` to drop the pointer. Whether
a bubble shows through walls is **not** part of the style — it is a checkbox on the Bubble node, because it
is a per-bubble decision rather than a theme one.

The built-in `default`, `holo` and `parchment` styles all ship a `bubble` section to copy from, and there is
a complete example at
[`docs/examples/resourcepack`](docs/examples/resourcepack).

### The in-game style editor

You do not have to write a style file to get a variant of one. In the NPC editor, **✎ Style editor…** (under
the style dropdown) opens a full-screen editor:

1. Pick a **base style** — colors and textures come from it.
2. Choose the **presentation**. For `screen`, pick an anchor, then **drag the test dialog** anywhere and
   **scroll** to scale it; the offsets and scale update as you go. World modes expose the numbers instead
   (height above the NPC, world scale), previewed at the screen center.
3. Set the **panel width** and **min height** — height is a floor, a long line still grows past it — with
   an optional **keep proportion** lock (`4:3`, `16:9`, or a plain height ÷ width) that moves one slider
   with the other. **Scale** is separate: it enlarges the whole panel, text included, where width reflows it.
   Then whether to **dim the background**.
4. **Save as** a name → `config/npcs_ld/styles/<name>.json`, available at once as `config:<name>` in every
   style dropdown.

So `holo` → anchor `center_right`, drag it in from the edge, save as `holo_right_middle_screen` is a few
seconds' work. The saved file is a **complete style**, not a diff against its base — drop it into a
resource pack under `assets/<ns>/npc_styles/` unchanged and it becomes `<ns>:holo_right_middle_screen`.

**Other screen sizes.** A position is an anchor plus an offset. The anchor is what travels:
`center_right` is the right edge on every screen. Size and offset are **window-relative** (see
[Styles](#styles--one-file-dialogs-and-bubbles)): they mean "this much at GUI scale 2 on a 1080p window",
and the panel keeps that same fraction of the screen — and its spot — at any resolution or GUI scale.
When you release a drag, the editor re-expresses the spot as the **nearest anchor plus a small offset**,
so a panel dragged into a corner is saved anchored to that corner, and stays there on a smaller screen
instead of falling off it.

Styles are client-side, so a `config:` style is personal: on a server, other players see the default unless
they have the same file. Ship it in a resource pack for them.

## NPC presets — one file, everything

**≡ → NPC preset…** writes a single JSON with the NPC's appearance **and every dialog it uses** — the open
graph plus everything reached through `open dialog` actions.

`/npcs_ld npc spawn preset <name>` spawns it: the bundled dialogs are written back under their own ids and
the NPC is pointed at them. Presets come from three places, later ones shadowing earlier:

1. datapacks — `data/<ns>/npc_presets/**` → `<ns>:sub/name` (read-only)
2. this instance — `config/npcs_ld/presets/**` → `sub/name`
3. this world — `<world>/data/npcs_ld/presets/**` → `sub/name`

Subfolders work in all three, so `presets/quests/mayor.json` is simply the preset `quests/mayor`.
`/npcs_ld npc export` always writes to the config or world folder; re-exporting over an existing file keeps
its `comment`. Spawning rewrites `open dialog` targets inside the bundled graphs alongside the NPC's own
dialog, so a chain spawned from a datapack keeps working after that datapack is removed.

One thing a preset does **not** carry: the actual **equipment items**. It keeps the hidden-slot flags, but
the stacks themselves live only on the entity — re-equip a freshly spawned preset NPC in the editor, or
script it with `/item replace entity <npc> armor.head with …`.

Ready-made: [`docs/example-presets/farmer_bram.json`](docs/example-presets/farmer_bram.json) — drop it into
`config/npcs_ld/presets/` and spawn it.

## Datapacks & resource packs

Two complete, working examples live in [`docs/examples`](docs/examples) and are parsed by the test suite, so
they always match the current schema.

**[`docs/examples/datapack`](docs/examples/datapack)** — copy into `<world>/datapacks/`, then `/reload`:

```
pack.mcmeta
data/npcs_ld_example/npc_dialogs/guide.json    →  dialog  npcs_ld_example:guide
data/npcs_ld_example/npc_presets/guide.json    →  preset  npcs_ld_example:guide
data/npcs_ld_example/npc_*/smith.json, mayor.json  →  a quest for two NPCs who are rivals
```

```
/npcs_ld npc spawn preset npcs_ld_example:guide
/npcs_ld npc spawn preset npcs_ld_example:smith
/npcs_ld npc spawn preset npcs_ld_example:mayor
```

The `guide` dialog is a small tour of the newer features: an `in_world` line you can walk around, a
self-continuing narration line, a **Split** firing two actions plus a line, a **Merge** collecting both
endings, and an idle loop whose bubble is hushed while you are talking to the NPC.

The smith gives the quest *Lost iron*, and the mayor would like the iron too. Hand it to either and the other thinks less of
you: two dialogs, two [reputations](#reputation) and a tie between them.

**[`docs/examples/resourcepack`](docs/examples/resourcepack)** — copy into `resourcepacks/` and enable it:

```
pack.mcmeta
assets/npcs_ld_example/npc_styles/slate.json   →  style  npcs_ld_example:slate
```

Point an NPC at it with `/npcs_ld npc set <npc> style npcs_ld_example:slate`, or per dialog node in the
inspector.

## Commands

The **whole `/npcs_ld` tree requires operator level 2**, not just spawning.

```
/npcs_ld npc spawn [name]                    spawn an NPC — the name is greedy ("Old Man Bram" works), Markdown
/npcs_ld npc spawn preset <preset>           spawn from a preset (appearance + dialogs)
/npcs_ld npc set <npc> name <name…>          display name, greedy, Markdown ({#ffaa00}**Bram**{/})
/npcs_ld npc set <npc> skin default|player|url <value>
/npcs_ld npc set <npc> model auto|classic|slim
/npcs_ld npc set <npc> dialog <id>|none      point at a dialog, or detach it
/npcs_ld npc set <npc> style <id>|none
/npcs_ld npc set <npc> invulnerable|namevisible <bool>
/npcs_ld npc set <npc> scale <0.1–10>
/npcs_ld npc set <npc> reputation <id>|none  whose regard it speaks for
/npcs_ld npc set <npc> visible_when always|<conditions>   who sees it (JSON)
/npcs_ld npc find [text]                     where NPCs stand
/npcs_ld npc export <npc> <preset> [world]   write a one-file preset (config folder, or the world's)
/npcs_ld npc presets                         list presets from every source
/npcs_ld npc remove <npc>                    remove an NPC
/npcs_ld dialogs list                        every loaded dialog with its problem status
/npcs_ld dialogs validate <id>               print a dialog's problems
/npcs_ld dialogs dump <id>                   re-encode to the log and check the round trip is stable
/npcs_ld dialogs reload                      re-read local dialogs and the server lang overrides (config/npcs_ld/lang)
/npcs_ld editor <id>                         open the dialog editor on any dialog
/npcs_ld dialog pause [player]               put the conversation away (what a relog does; 'continue' resumes it)
/npcs_ld dialog continue [player]            pick the parked conversation back up where it stood
/npcs_ld dialog end [player]                 end the conversation for good, active or parked — the unstick command
/npcs_ld talk <id> [player]                  start a dialog without an NPC (default: you)
/npcs_ld flags list [player]                 per-player dialog flags
/npcs_ld flags set <player> <key> <value…>
/npcs_ld flags clear <player> <key>
/npcs_ld flags reset <player>
/npcs_ld quests list|check|reload            every quest / what is wrong with them / re-read the settings
/npcs_ld quests info <quest> [player]        how the quest is made and where the player stands in it
/npcs_ld quests take|fail|forget <players> <quest>
/npcs_ld quests step <players> <quest> <step>
/npcs_ld quests complete <players> <quest> [ending]   without the dialog's rewards
/npcs_ld quests event <players> <event> [times]       for "something happened" objectives
/npcs_ld quests settings [key] [value]       switch any part on or off
/npcs_ld quests editor                       the overview: quests, map, reputation, settings
/npcs_ld reputation list [player] | reload
/npcs_ld reputation get <player> <id>
/npcs_ld reputation add|set <players> <id> <points>
/npcs_ld reputation clear <players> <id>
```

Poses and everything else on the NPC — no gravity, silent, equipment and hidden slots, mob model, per-part
pose values — have no command form: use the NPC editor (or `/data modify entity <npc> NpcData…`).

## File locations

| What | Where |
|---|---|
| Dialogs (world) | `<world>/data/npcs_ld/dialogs/…` → `world:` ids |
| Dialogs (instance) | `config/npcs_ld/dialogs/…` → `config:` ids |
| Dialogs (datapack) | `data/<ns>/npc_dialogs/…` → `<ns>:sub/name` |
| NPC presets (world / instance) | `<world>/data/npcs_ld/presets/…`, `config/npcs_ld/presets/…` |
| NPC presets (datapack) | `data/<ns>/npc_presets/…` → `<ns>:sub/name` |
| Styles (dialogs + bubbles) | `assets/<ns>/npc_styles/<name>.json` (resource packs) |
| Styles (this client) | `config/npcs_ld/styles/…` → `config:sub/name` (the style editor saves here) |
| Poses (client) | `config/npcs_ld/poses/` |
| Editor settings | `config/npcs_ld/editor.json` |
| Journal settings (this client) | `config/npcs_ld/journal.json` |
| Reputations (world / instance / datapack) | `<world>/data/npcs_ld/reputations/…`, `config/npcs_ld/reputations/…`, `data/<ns>/npc_reputations/…` |
| Quest settings (server) | `config/npcs_ld/quests.json` |
| Quest templates (instance / datapack) | `config/npcs_ld/quest_templates/…`, `data/<ns>/quest_templates/…` |
| Dialog flags, where a player is in each quest | `<world>/data/npcs_ld/flags.dat` |
| Quest progress, reputation points | `<world>/data/npcs_ld/quests.dat`, `reputation.dat` |
| Parked conversations | `<world>/data/npcs_ld/parked.dat` |

## Addon API

Other mods can register their own conditions, actions and node types through the `npcs_ld` and
`npcs_ld_client` entrypoints, work with the quests and reputations made in dialogs, and show quests of their
own in the journal — see [`API.md`](API.md).

## Compatibility

All optional: each activates only when its mod is installed, and the editor's condition and action pickers
gain a **"from"** dropdown — *Vanilla*, then one group per mod — the moment any of them is present.

| Mod | Conditions | Actions |
|---|---|---|
| [Pufferfish's Skills](https://modrinth.com/mod/pufferfishs-skills) | skill unlocked / locked · category unlocked · points left / total / spent, level, xp | unlock or lock a skill · give / take points, xp, or a % of the current level (one action, three units; points show under the `npcs_ld:dialog` source) · unlock / lock / reset a category · open the skills screen |
| [FTB Quests](https://modrinth.com/mod/ftb-quests) | quest completed / started / available (per team) · task completed / started / available · reward claimed — one reward, or every reward of a quest | complete a quest, a single task, or a whole **chapter** (every quest in it) · **reset** a quest, task or chapter (FTB's own reset path — a quest reset clears its tasks and the player's claimed rewards, so claim-then-reset makes a quest repeatable; a chapter reset cascades over every quest in it) · claim a reward · open the quest book, optionally on a quest |
| [Spell Engine](https://modrinth.com/mod/spell-engine) | has spells — any / all / at least N of a picked set, in the held item, the equipped spell book, or anywhere · **spells known (count)** — a counting condition: in a Wait For, "bind N *more* spells from now" · **spells cast** — Wait For only: "cast (these) spells N times", counted from when the wait starts · **spells bound** — Wait For only: bind N spells at the Spell Binding Table (any, a picked set, or anything from one pool), counted from when the wait starts; *only a bind that fills its pool* turns it into "finish your book" — needs Spell Engine 1.10.7+, and spells gained any other way (the level-up choice screen, an add-spells action) never count | add or remove a set of spells on the held item or the spell book |
| [Combat Roll](https://modrinth.com/mod/combat-roll) | **rolls made** — Wait For only: "roll N times", counted from when the wait starts; only real rolls count (a press on cooldown or in mid-air doesn't) | — |
| [Waystones](https://modrinth.com/mod/waystones) | waystone activated — by name, or any at all · **waystones activated (count)** — a counting condition: in a Wait For, "activate N *more* waystones from now" | activate or forget a waystone for the player · teleport the player to a waystone, free or charging the usual warp costs — all by the waystone's given name, case-insensitive, or by its position (`120 64 -8`), which no player's waystone of the same name can get in the way of |
| Economy_LD | balance within a band (at least / at most) · **bought from a shop** — Wait For only: the player buys N items (any, or one item/`#tag`) from any shop | give / take / set balance — a failed take does nothing, so gate paid branches behind a balance condition |
| [Trinkets](https://modrinth.com/mod/trinkets) | trinket equipped — an item or `#tag` (with optional data-component matching) in a slot: `hand/ring`, a bare `ring` for every group, empty for any slot; polls live state, so behind a Wait For it reads "put it on" | give a trinket into the first free slot that accepts it (data components included; falls back to a vanilla give when none is free) · clear trinket slots — all, one slot, or one item/`#tag`; removed items are destroyed like `/clear`, unequipped into the inventory, or dropped · **extra trinket slots** — grant this player more (or fewer) copies of a slot, persistently; keyed, so re-running the dialog replaces the bonus instead of stacking it |
| [Open Parties & Claims](https://modrinth.com/mod/open-parties-and-claims) | standing in a claim — who owns the chunk you are in: `any` claim, your `own`, a `party` member's, an `ally`'s, a `server` claim, or `wilderness` · **claimed chunks (count)** — a counting condition over the player's claimed (or, with `forceload`, forceloaded) chunks: in a Wait For, "claim N *more* chunks from now" · **chunks claimed** — Wait For only: counts successful claim *events* rather than the net total, so a player at their claim limit can unclaim and reclaim a chunk to pass the step | **grant bonus claims** — raises (or lowers — deltas stack) the player's bonus chunk-claim / forceload allowance · **unclaim ALL player chunks** — removes every claim the player owns, optionally only in one dimension; server claims and other players untouched |
| [Dungeon Difficulty](https://modrinth.com/mod/dungeon-difficulty) | — | no types of its own: the vanilla **give item** action grows a *power level* field, scaling the given item exactly like the mod's own loot |
| [EMI](https://modrinth.com/mod/emi) | — | item-picker side panels and drag & drop into any item field · EMI keeps its item pages out from under a pinned dialog (exclusion area) |
| BusyLib | player busy / free — overall or for one reason (`duels_ld:duel`, `arenas_ld:dungeon`, …) | — |

> NeoForge: the core mod and every MultiLoader integration above (Pufferfish's Skills, FTB Quests, Spell
> Engine, Waystones, Open Parties & Claims, Dungeon Difficulty, BusyLib) work on both loaders — the compat is compiled once in the
> shared common module, and the spell-book check knows both slot systems (Trinkets on Fabric, Curios on
> NeoForge). Fabric-only remain: **Economy_LD** (the mod itself has no NeoForge build), **Trinkets**
> (Fabric-only by nature — a Curios integration would be its NeoForge sibling) and the **EMI**
> item-picker integration.

FTB Quests also gets a **task**: *Talk to NPC* (`npcs_ld:talk_to_npc`), completed when the player starts a
conversation whose dialog id and/or NPC name match — leave either empty for "any". Quest objects are picked
from the loaded quest book by title and stored by FTB's hex code.

Fields that take several ids (the spell lists) open a **multi-select picker**: a searchable checkbox list,
with what is already picked pinned to the top and shown by name.

Spell Power and any other attribute-based mod need no compat at all: the vanilla **attribute value**
condition reads any registered attribute.

**Example:** [`docs/examples/compat`](docs/examples/compat) is a third datapack — a *Mentor* NPC that teaches
a spell you lack (and pays a quarter-level of skill XP for it), hands out a skill point when you have none
left, and turns in an FTB quest then opens the book on the next one. It needs all three mods; the FTB codes in
it are placeholders to swap for your own. A dialog that uses a type from a mod you do not have is skipped at
load with a log line, so the other examples are unaffected.

```
/npcs_ld npc spawn preset npcs_ld_example_compat:mentor
```

For your own mod, the same hooks are public — `DialogEvents` (conversation started / ended),
`Forms.group`, `SuggestionPicker.register` — see [`API.md`](API.md).

## License / credits

NPCs_LD is released under the [MIT license](LICENSE.txt). VectorLib, bundled inside the jar, is MIT as
well, and its license rides along in the jar. Special thanks to **lorp_ooo** for the mod icon.
Pose editor UX inspired by [Easy NPC](https://github.com/MarkusBordihn/BOs-Easy-NPC) (MIT).
