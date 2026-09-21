# Changelog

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
