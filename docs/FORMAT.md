# NPCs_LD — hand-authoring reference

Generated from the codecs and commands in `common/` and `fabric/` (not from the README), Sept 2026, and
updated for the 12 Sep 2026 fix pass (`docs/ISSUES-2026-09-12.md`, section A). Keep it in sync with the
code: when a codec field, default or validation changes, change it here too. `FormatDocTest` enforces the
skeleton — vanilla type ids both ways and every codec field key named in its section — so a missing type
or field fails the build; defaults, ranges and prose remain on the author's honor.

Four parts: dialog graph format, condition/action types, NPC presets & commands, quests & reputation.

# Part 1 — Dialog graph JSON

Condition and action payloads are in Part 2; only their wrapper keys are shown here.

## 1. Where files live and what id they get

`DialogManager` loads from three sources, later overriding earlier ids:

| Source | Path | Resulting id |
|---|---|---|
| datapack / mod jar | `data/<ns>/npc_dialogs/<name>.json` | `<ns>:<name>` |
| server config | `config/npcs_ld/dialogs/**/<name>.json` | `config:<sub/name>` |
| world | `<world>/data/npcs_ld/dialogs/**/<name>.json` | `world:<sub/name>` |

- Config/world folders are scanned recursively; the relative path (minus `.json`) is lower-cased to build the id. A name that is not a valid `ResourceLocation` path is skipped with a warning.
- Config/world files are parsed **leniently** (comments, trailing commas, unquoted keys allowed). Datapack files go through vanilla JSON loading (strict).
- The id is *not* stored inside the file; there is no `id` or version field at the top level. The file name is the id. An NPC references it by that id (`NpcData` has `"dialog": "<ns>:<name>"`).
- There is no schema-version field. Backwards compatibility is handled per-field (legacy `condition` on `wait_for`, legacy pin-less groups, type aliases via `TypeRegistry`).
- Parse: `DialogGraph.CODEC.parse(RegistryOps(JsonOps), json)`. A codec failure (including a **duplicate node id**) logs `Failed to parse dialog <id>: ...` and the file is dropped. After a successful parse `GraphValidator.validate` runs; problems are logged (ERROR/WARNING) but **the graph still loads** so it can be opened and fixed in-game. **The editor refuses to save a graph with ERRORs** (client pre-check plus `EditorServer.save` / `saveNpcPreset`, reply `not saved: N error(s), first: …`). `/npcs_ld dialogs validate` returns failure (0) when errors exist.
- Reload: `/reload` re-reads datapacks and rescans both local folders; `/npcs_ld dialogs reload` rescans only the folders (and the server lang overrides).
- The editor writes files with pretty-printed Gson (`disableHtmlEscaping`), field order as listed in the codecs below.

## 2. Top-level file (`DialogGraph`)

```jsonc
{
  "title":   "string",           // optional (no default; absent when unset)
  "comment": "string",           // optional author note
  "nodes":   [ <node>, ... ],    // REQUIRED (may not be empty -> validator ERROR "graph has no nodes")
  "edges":   [ <edge>, ... ],    // optional, default []
  "entries": [ <entry>, ... ]    // optional, default []  (root graph must have >=1 -> else ERROR)
}
```

- Node ids must be unique within a graph level: a duplicate is a codec error (`duplicate node id 'x'`).
- Entries are de-duplicated by `target` (first occurrence kept, authoring order preserved).
- The same JSON shape is used for a group's nested `"graph"` (see `group` node).

### Edge

```jsonc
{ "from": "nodeId", "from_port": "next", "to": "nodeId", "to_port": "in", "points": [ {"x":0,"y":0} ] }
```

| key | type | required | default |
|---|---|---|---|
| `from` | string node id | yes | — |
| `from_port` | string output port name | no | `"next"` |
| `to` | string node id | yes | — |
| `to_port` | string input port name | no | `"in"` |
| `points` | list of `{"x": float, "y": float}` | no | `[]` (editor reroute waypoints only) |

Two edges with identical `from/from_port/to/to_port` are the same connection; a hand-written file with an exact duplicate keeps both and the validator then reports "output 'X' has more than one edge" if the port is single.

### Entry

```jsonc
{ "target": "nodeId", "comment": "optional string" }
```

`target` required. There is no condition/priority on the entry itself: point the entry at `condition`/`gate` nodes; the runtime follows every entry wire, forks through `true`/`false` branches, collects the non-condition nodes reached, and picks the one with the highest `dialog.priority` (non-dialog nodes count 0; ties keep entry order). Entry edges always land on the standard `in` port (group: its topmost flow input pin; merge: `in1..`).

### Node position

```jsonc
"pos": { "x": 0.0, "y": 0.0 }      // both floats REQUIRED if "pos" is present; "pos" itself optional, default {0,0}
```

`pos` matters beyond layout: **option order** (top→bottom by `y`, then `x`) and **group port order** (pins sorted by `y`, then `x`).

### Common node keys (every node type)

| key | type | required | default |
|---|---|---|---|
| `type` | `ResourceLocation` string, e.g. `"npcs_ld:dialog"` | yes | — (namespace required — a bare `"dialog"` resolves to `minecraft:dialog` and fails with `Unknown node type`) |
| `id` | string, unique in its graph level | yes | — |
| `pos` | `{x,y}` | no | `{0,0}` |
| `comment` | string | no | absent |

## 3. Annotated minimal example

```jsonc
{
  "title": "Minimal",
  "nodes": [
    { "type": "npcs_ld:dialog", "id": "hello", "pos": {"x":0,"y":0},
      "text": "Hi, **{player}**!" },                              // text = Markdown string or text-component object
    { "type": "npcs_ld:option", "id": "o_yes", "pos": {"x":260,"y":-60}, "text": "Yes" },
    { "type": "npcs_ld:option", "id": "o_no",  "pos": {"x":260,"y":60},  "text": "No" },   // shown below o_yes (larger y)
    { "type": "npcs_ld:condition", "id": "c_rich", "pos": {"x":260,"y":140},
      "condition": { "type": "npcs_ld:item", "item": "minecraft:emerald", "count": 2 } },
    { "type": "npcs_ld:option", "id": "o_buy", "pos": {"x":470,"y":140}, "text": "Buy", "lock_mode": "disable" },
    { "type": "npcs_ld:action", "id": "a_give", "pos": {"x":520,"y":-60},
      "actions": [ { "type": "npcs_ld:give_item", "item": "minecraft:bread", "count": 1 } ] },
    { "type": "npcs_ld:dialog", "id": "bye", "pos": {"x":780,"y":0}, "text": "Bye." }
  ],
  "edges": [
    { "from": "hello", "from_port": "options", "to": "o_yes" },      // to_port defaults to "in"
    { "from": "hello", "from_port": "options", "to": "o_no" },
    { "from": "hello", "from_port": "options", "to": "c_rich" },     // gate an option through a condition
    { "from": "c_rich", "from_port": "true", "to": "o_buy" },        // false branch unwired -> option hidden/disabled
    { "from": "o_yes", "to": "a_give" },                             // from_port defaults to "next"
    { "from": "a_give", "to": "bye" },
    { "from": "o_no", "to": "bye" }
  ],
  "entries": [ { "target": "hello" } ]
}
```

Unwired flow ports end the conversation (or, in an idle loop, restart at the passive entry).

## 4. Port model

Two port kinds: `FLOW` (conversation flow) and `BOOL` (boolean value). An edge may only join ports of the same kind. Multiplicity:

- `flowIn(name)` – multi (many wires may arrive).
- `flowOut(name)` – single (one wire) → validator ERROR "output 'X' has more than one edge".
- `flowOutMulti(name)` – multi (`options` on dialog, `out` on input pin).
- `boolOut(name)` – multi (`value` can feed several consumers).
- `boolIn(name, multi)` – `inputs` on gate and `visible` on bubble are multi; a bool output-pin `in` and a bool group input port are single.

Standard names: `in`, `out`, `next`, `options`, `true`, `false`, `value`, `inputs`, `success`, `timeout`, plus `visible` (bubble), `out1..outN` (random/split), `in1..inN` (merge), and pin ids (group).

## 5. Node types (namespace `npcs_ld`)

### `npcs_ld:dialog` — an NPC line

| key | type | required | default |
|---|---|---|---|
| `text` | Markdown string or text-component JSON | yes | — |
| `speaker` | Markdown string or text-component JSON | no | NPC display name |
| `style` | ResourceLocation string (style id, e.g. `"npcs_ld:holo"`) | no | NPC default style |
| `presentation` | `"screen"` \| `"world_anchored"` \| `"in_world"` \| `"pinned"` | no | style's placement mode |
| `priority` | int | no | `0` |
| `auto_continue` | int 0..72000 | no | `0` (= never) |
| `highlight` | string (a mod's screen-part id, e.g. `"eden_ld:hub/tab/mail"`) | no | none |

Ports: in `in` (flow, multi); out `options` (flow, multi), `next` (flow, single).
- `presentation` is validated by the codec (`DialogNode.PRESENTATIONS`); any other string fails to parse.
- `style` references a style loaded from `assets/<ns>/npc_styles/*.json` or client `config/npcs_ld/styles/**`; unknown ids log a warning and fall back to the default style.
- `text`/`speaker` are [Markdown](#text-formatting-markdown) with `{player}`, `{t:lang.key}` placeholders, or text-component objects. Headings and `{size:}` apply in `text`; in `speaker` they are drawn at normal size + validator WARNING.
- `auto_continue` counts from when the text finished typing, only when no enabled option exists.
- `highlight` spotlights that part of the open VectorLib screen while the line shows (the rest dims, the part gets a pulsing outline; nothing is drawn while the part isn't on screen). Meant for `pinned` lines, which leave screens visible. Ids come from the mods that name their parts (VectorLib `Spotlight.register`); the editor lists them.

### `npcs_ld:option` — a player choice

| key | type | required | default |
|---|---|---|---|
| `text` | Markdown string or text-component JSON (one line: headings and sizes drawn at normal size + WARNING) | yes | — |
| `lock_mode` | `"hide"` \| `"disable"` | no | `"hide"` |

Ports: in `in` (flow, multi); out `next` (flow, single).
Must be reached from a dialog's `options` port, directly or via `condition`/`gate` `true`/`false` branches (possibly through group pins). Options are offered sorted by `pos.y` then `pos.x`. If the branch to the option fails it is hidden (`hide`) or shown greyed out (`disable`).

### `npcs_ld:condition`

| key | type | required |
|---|---|---|
| `condition` | condition object `{ "type": "npcs_ld:<cond>", ... }` | yes |

Ports: in `in` (flow, multi); out `true` (flow, single), `false` (flow, single), `value` (bool, multi).

### `npcs_ld:action`

| key | type | required |
|---|---|---|
| `actions` | list of entries | yes |

Each entry is **either** a bare action object `{ "type": "npcs_ld:<action>", ... }` **or** a titled wrapper `{ "title": "string", "action": { "type": ..., ... } }`. An entry without a title is always written back bare. Actions run in list order, then flow leaves via `next`.
Ports: in `in`; out `next` (single).

### `npcs_ld:gate`

| key | type | required |
|---|---|---|
| `mode` | `"and"` \| `"or"` \| `"xor"` \| `"not"` | yes |

Ports: in `in` (flow, multi), `inputs` (bool, multi); out `true`, `false` (flow, single each), `value` (bool, multi).
`not` = true when no input is true. Wire condition/gate `value` → gate `inputs`.

### `npcs_ld:wait`

| key | type | required | default |
|---|---|---|---|
| `ticks` | int 1..72000 | no | `20` |

Ports: in `in`; out `next` (single).

### `npcs_ld:wait_for`

| key | type | required | default |
|---|---|---|---|
| `conditions` | list of condition objects | no | `[]` |
| `condition` | single condition object (legacy) | no | — |
| `mode` | `"all"` \| `"any"` | no | `"all"` |
| `timeout_ticks` | int 0..72000 | no | `0` = wait forever |
| `abandon_radius` | double 0..1024 | no | `0` = off (a respawn outside it doesn't count as leaving until the player comes back inside) |
| `show_progress` | bool | no | `false` |
| `progress_label` | Markdown string (one line: headings and sizes drawn at normal size + WARNING) | no | `""` |

Ports: in `in`; out `success` (single), `timeout` (single).
`condition` (singular) is read only when `conditions` is empty/absent; the editor always writes `conditions`. Writing both = `conditions` wins. Only one client-reported condition (`key` / `screen_open` / `part_shown`) per wait_for is allowed — a second one is a validator ERROR.

### `npcs_ld:random`

| key | type | required | default |
|---|---|---|---|
| `weights` | list of doubles | no | `[1.0, 1.0]` |

Ports: in `in`; out `out1`..`outN` where N = `weights.length`, plus a spare `out(N+1)` that the editor uses to grow. Each `outK` single. Only wired outputs participate; weight of `outK` = `weights[K-1]`. Wiring past `weights` gives that output weight 1 and a validator WARNING — set `weights` to match the number of wired outputs.

### `npcs_ld:split`

| key | type | required | default |
|---|---|---|---|
| `exits` | int 1..32 | no | `2` |

Ports: in `in`; out `out1`..`out<exits>` plus spare `out<exits+1>` (all single). Every wired exit runs in port order; only the first exit that shows a line or starts a wait "claims" the screen.

### `npcs_ld:merge`

| key | type | required | default |
|---|---|---|---|
| `inputs` | int 1..32 | no | `2` |

Ports: in `in1`..`in<inputs>` plus spare `in<inputs+1>` (flow, multi each); out `next` (single). There is **no** port named `in` — edges into a merge must set `"to_port": "in1"` etc. Entry edges may target a merge.

### `npcs_ld:quest_start` — takes a quest, and is its step 1

A quest is the set of nodes that name the same `quest`, in any dialogs. A player's place in it is the dialog flag of that name: the step's number, then `completed` or `failed`.

| key | type | required | default |
|---|---|---|---|
| `quest` | string `[a-z0-9_.-]{1,64}`, not `completed`/`failed` | yes | — |
| `title` | Markdown string | no | `""` (the journal shows the id + WARNING) |
| `category` | string | no | `"side"`; the heading in the journal: `story`, `side`, `event`, `contract`, or any word (lang key `npcs_ld.quest_category.<word>`) |
| `icon` | item id | no | absent = by category |
| `ahead` | `"usual"` \| `"secret"` \| `"open"` | no | `"usual"`: on the journal's map before the player comes to it as `shown.map` says; `"secret"` = not a trace, `"open"` = by its name as long as there is a map |
| `branch` | string | no | `""`: the map shows it among the quests of the NPC it is taken from (of the quest before it, when no NPC has its dialog); a word of your own gathers quests of several NPCs in one branch, named by the lang key `npcs_ld.quest_branch.<word>` or else by the word itself |
| `text` | Markdown string | no | `""` = the journal keeps the last step's words |
| `objectives` | list of objectives ([Part 4](#part-4--quests-and-reputation)) | no | `[]` = the way on leads through a conversation |
| `mode` | `"all"` \| `"any"` \| `"in_order"` | no | `"all"`; optional objectives are never waited for |
| `target` | target ([Part 4](#part-4--quests-and-reputation)) | no | absent; where to go while no objective says it better |
| `after` | list of quest ids | no | `[]`; must have been completed first. Once is enough: a quest that is being repeated locks nothing again |
| `requires` | list of conditions | no | `[]`; must all hold for the quest to be taken |
| `closes` | list of quest ids | no | `[]`; cannot go together with this one, both ways round. Taking either fails the other if it is under way. The one that failed so can't be taken back while the other is under way; once it is completed, the other is closed for good. If it fails instead, `retry_after` says when the first may be taken again. An answer that leads straight to a `quest_start` says which quests it fails (`shown.option_hints`) |
| `time_limit` | int seconds ≥0 | no | `0` = none; counts only while the player is online |
| `fail_on_death` | bool | no | `false` |
| `repeat_after` | int seconds, or `-1` | no | `-1` = once only; real time from completing it |
| `retry_after` | int seconds, or `-1` | no | `0` = at once; `-1` = never again after failing |
| `consequences` | `"none"` \| `"direction"` \| `"numbers"` | no | `"direction"`: ▲/▼ without points; what players are told of a hand-in's effect on reputations before they choose |

Ports: in `in`; out `next` (the player has the quest now, from this moment or before), `advanced`, `locked` (it cannot be taken), `failed` (time ran out, a death, a quest that closes it).
`advanced` and `failed` are followed **by the quest itself**, wherever the player is and whoever they talk to. Actions there run at once; a line shows pinned and passes by itself unless the node sets its own `presentation` or has options, and waits if the player is in another conversation. For a dead player they wait until the respawn, so nothing is given into a grave, and then go the same way: actions at once, even with another conversation open. A walk that is lost (its node was deleted, `/npcs_ld dialog end`) is begun again.

### `npcs_ld:quest_step`

| key | type | required | default |
|---|---|---|---|
| `quest` | string | yes | — |
| `step` | int 2..9999 | yes | — |
| `back` | bool | no | `false` = a player already past this step stays there |
| `text` | Markdown string | no | `""` = the journal keeps the last step's words |
| `objectives` | list of objectives ([Part 4](#part-4--quests-and-reputation)) | no | `[]` = the way on leads through a conversation |
| `mode` | `"all"` \| `"any"` \| `"in_order"` | no | `"all"`; optional objectives are never waited for |
| `target` | target ([Part 4](#part-4--quests-and-reputation)) | no | absent; where to go while no objective says it better |

Ports: in `in`; out `next` (always), `advanced` (all is done; followed by the quest itself, once).
Does nothing for a player who does not have the quest. A step whose `advanced` is not wired and that is not the last one tells the player to talk to whoever has the next step.

### `npcs_ld:quest_end` — hands a quest in

| key | type | required | default |
|---|---|---|---|
| `quest` | string | yes | — |
| `outcome` | string | no | the node's `id`; the ending's name for `quest` conditions |
| `text` | Markdown string | no | `""`; what the journal says from then on |
| `reputation` | map reputation id → points | no | `{}`; friends' and rivals' shares come on top |
| `take_items` | bool | no | `true` = what the objectives of the step it is handed in from asked for is taken; with `mode` `"any"` that is one of them. Things an earlier step only had the player carry stay with them: let `hand_in` or the `quest_deliver` action take those |
| `needs_ready` | bool | no | `true`; `false` ends the quest whatever is left to do. Nothing is taken from a player who is not that far yet |
| `recipient` | target | no | the NPC with this dialog |
| `listed` | bool | no | `true`; `false` keeps the journal silent about this ending |
| `from_step` | int 1..9999 | no | the quest's last step |

Ports: in `in`; out `next` (completed here and now, once — rewards belong behind it), `not_ready`. A player who does not have the quest goes no further. Give **before** talking: behind a line the player has to close, a reward is lost to whoever closes the conversation there (validator WARNING).
A quest may have several endings, in the dialogs of several NPCs; the first one reached is the one. The journal reads the rewards from the `action` nodes behind `next`, through lines, up to the first fork.

### `npcs_ld:quest_fail`

| key | type | required | default |
|---|---|---|---|
| `quest` | string | yes | — |
| `text` | Markdown string | no | `""`; why, for the journal |
| `reputation` | map reputation id → points | no | `{}` |

Ports: in `in`; out `next`. Fails the quest if it is under way.

### `npcs_ld:note`

| key | type | required | default |
|---|---|---|---|
| `text` | string (plain, not Component) | no | `""` |

No ports; never executed; exempt from the unreachable warning.

### `npcs_ld:passive_entry`

| key | type | required | default |
|---|---|---|---|
| `restart_delay` | int 1..72000 | no | `100` |

Ports: out `next` (single) only. Starts the NPC's idle loop (no player). Top-level graph only; one per graph is honoured. It is not listed in `entries`.

### `npcs_ld:bubble`

| key | type | required | default |
|---|---|---|---|
| `text` | Markdown string or text-component JSON | yes | — |
| `duration` | int 0..6000 | no | `0` (derive from text length, 60..200 ticks) |
| `range` | float 1..128 | no | `32.0` |
| `style` | ResourceLocation string | no | NPC's dialog style |
| `see_through` | bool | no | `false` |

Ports: in `in` (flow, multi), `visible` (bool, multi); out `next` (single). `visible` is evaluated per nearby player; wire a condition/gate `value` into it.

### `npcs_ld:group`

| key | type | required | default |
|---|---|---|---|
| `title` | string | no | `"Group"` |
| `graph` | nested DialogGraph object | yes | — |

Ports are **derived from pin nodes inside `graph`**: each `npcs_ld:input` pin becomes an input port named after the pin's `id`; each `npcs_ld:output` pin an output port; ordered by pin `pos.y` then `pos.x`. Flow pins → flow ports (input multi, output single); bool pins → bool ports (input single, output multi).
- An entry edge or a port-less arrival enters through the **topmost flow input pin**.
- Nested `graph.entries` should be empty; the sub-graph's starts are its input pins. Groups nest (depth 16).
- Legacy migration: a `graph` with no pins gets an input pin `in` (wired to each old `entries` target) and an output pin `next` (wired from every non-option node whose `next` was unwired). Ids `in_2`/`next_2` are used if taken.

### `npcs_ld:input` / `npcs_ld:output` — group pins

| key | type | required | default |
|---|---|---|---|
| `kind` | `"flow"` \| `"bool"` | no | `"flow"` |

Input pin: out `out` (flow multi, or bool multi). Output pin: in `in` (flow multi, or bool **single**). Only meaningful inside a `group.graph` (WARNING at root).

## 6. Wiring cheat-sheet

| Intent | Edge |
|---|---|
| plain flow | `{"from":"a","to":"b"}` (= `a.next → b.in`) |
| offer an option | `{"from":"dlg","from_port":"options","to":"opt"}` |
| gate an option | `dlg.options → cond.in`, then `cond.true → opt.in` |
| branch on a condition | `cond.true → x`, `cond.false → y` |
| feed a gate | `{"from":"cond","from_port":"value","to":"gate","to_port":"inputs"}` |
| per-player bubble visibility | `{"from":"gate","from_port":"value","to":"bubble","to_port":"visible"}` |
| wait_for outcomes | `wf.success → ...`, `wf.timeout → ...` |
| random/split exits | `from_port: "out1"`, `"out2"`, ... |
| merge inputs | `to_port: "in1"`, `"in2"`, ... ; `merge.next → ...` |
| into/out of a group | port name = pin id inside the group |
| entry filtered by state | `"entries":[{"target":"cond"}]`, then `cond.true/false → dialog nodes` |

Text fields (`text`, `speaker` on dialog; `text` on option/bubble; `message.text`; `npc.name`) are Markdown strings (below) or vanilla text-component objects/arrays. `wait_for.progress_label` is a Markdown string. `note.text`, `group.title`, `title`, `comment` are plain strings.

### Text formatting (Markdown)

Applies to every text field above, to `wait_for.progress_label`, and to `{t:}` values (npc_lang tables; the client's lang files, for `{t:}` keys only). `MarkdownText` (VectorLib, `net.ledok.vectorlib.text`) parses, `Codecs.TEXT` is the codec.

- **Emphasis:** `**bold**`, `*italic*`, `***bold italic***`, `__underline__`, `~~strikethrough~~`, `||obfuscated||`. A `*` run of 1–3 and a `_`/`~`/`|` run of exactly 2 is a marker; any other run is literal (single `_` never styles: `snake_case`, `x_x`). An opening marker must be followed by a non-space, a closing one preceded by a non-space (skipping matched span tokens); a marker that can do neither is literal. Markers pair within one line only; unmatched markers are literal. Overlaps nest: a closer discards the openers opened after its match (`**a *b** c*` → bold `a *b`, then literal ` c*`); `*` and `**` never pair with each other, `***` pairs with either and splits (`***a** b*` → `a` bold italic, ` b` italic).
- **Spans:** `{#rrggbb}` (6 hex digits, any case) and `{size:N}` (`N` = 1–4 digits with optional 1–4 decimals) open, `{/}` closes the innermost open span of either kind. Spans may run across newlines; the innermost color and the innermost size win (sizes don't multiply). An opener never closed and a `{/}` closing nothing stay literal + WARNING; `{#ff88}`-style colors and `{size:big}`-style sizes stay literal + WARNING; a size outside 0.5–4 is kept, clamped when drawn + WARNING.
- **Headings:** a line starting exactly `# ` (2×), `## ` (1.5×), `### ` (1.25×) or `-# ` (0.75×, color blended 40% toward grey unless the run has its own color) is a heading; the marker and one space are removed and the rest of the line up to the newline is sized. `#Title`, `####`, ` # x` (leading space), `\# x` and `#` elsewhere are literal. A `{size:}` span inside a heading line overrides the heading's scale; `-#` subtext stays muted. Headings don't imply bold.
- **Where sizes apply:** dialog `text`, bubble `text` (and the history log / editor previews). In option `text`, `speaker` and `progress_label` → normal size + WARNING; in `message.text` → normal size + WARNING; in `npc.name` → normal size (name tags). Sizes travel as a `Style` insertion `npcs_ld:size|<h1|h2|h3|sub>|<value>`, which vanilla ignores.
- **Escapes:** `\*` `\_` `\~` `\|` `\{` `\#` `\\`; a backslash before anything else is literal (`C:\dir`). An escaped `{` is its own text node, so `\{player}` shows `{player}` and is never filled.
- **Legacy `§` codes are dropped:** a `§` and the character after it (just the `§` before a newline or at the end) are removed when a text is read — in Markdown strings, `{t:}` values and the literal strings of component objects — and never style anything. Markers on either side of one still pair (`**§cBold**` → bold `Bold`).
- **Placeholders are opaque:** `{name}`, `{name:arg}`, `{name|a|b}` (e.g. `{t:a**b}`, `{item:#minecraft:logs|x12}`, `{image:ns:p|64x64}`, `{player_head|32x32}`, `{npc_head|left}`) are never parsed as Markdown inside. Not supported, kept literal: lists, links, code spans, quotes, rules.
- **Canonical form** (what the editor and exports write): colors lowercase `{#rrggbb}` (named colors as hex); spans closed at each line end and reopened on the next line, after its heading marker; a size span always outside a color span; emphasis markers opened longest-interval first (ties **B I U S O**); escapes only where needed — `\` and `*` always, `_` `~` `|` next to the same character, `{` where it would start a span, a `{/}` or a placeholder split by formatting, `#`/`-#` that would read as a heading; `{size:}` values canonical (`1.50` → `1.5`). The writer re-parses its output and falls back to JSON on any difference.
- **JSON fallback:** a text Markdown can't express — `translate`/`keybind`/`score`/`selector`/`nbt` contents, `clickEvent`, `hoverEvent`, `font`, `insertion`, a heading on part of a line, emphasis starting or ending on a space — is written as the vanilla component object (a plain-literal fallback is written as `{"text": …}`, never a bare string). Only a field whose whole value is a string is Markdown: **inside a JSON component object or array, strings are plain text** (`{"text":"**x**"}` is the literal `**x**`, written back as `"\\*\\*x\\*\\*"`). In NBT (entity data) a Markdown name is a string tag.

Enums (`lock_mode`, gate `mode`, wait_for `mode`, pin `kind`) are lowercase constant names (`Codecs.lowercaseEnum`).

## 7. Validator rules

**ERROR** (logged; graph still loads; blocks saving from the editor; `dialogs validate` fails):

- graph (or a group's `graph`) has no nodes
- root graph has no `entries`
- entry `target` is not a node id
- entry targets a node that cannot be started at: `option`, `input`, `output`, `note`, or any node without a flow input named `in` — except `group` and `merge`
- edge `from`/`to` references an unknown node; `from_port`/`to_port` is not a port of that node
- port kind mismatch (FLOW vs BOOL)
- an `option` reached from anything other than a dialog's `options` port or a condition/gate branch
- a dialog's `options` port wired to anything other than `option`/`condition`/`gate` (or a group/pin leading to those)
- more than one edge on a single output or single input
- an action needs a permission level above what can be granted
- a wait_for with more than one client-reported condition (key / screen)
- a bad `quest` id; a `quest_step` with step 1; an objective whose condition only works in a conversation; a target that names nothing, or several things; `requires` or an objective that asks whether the quest itself can be taken or handed in, straight or round through others (asked in such a circle, the answer is always no); steps with nothing to do whose `advanced` leads round in a circle

**WARNING** (never blocks):

- option with nothing on `in` / option whose `next` is unwired
- `auto_continue > 0` on a dialog that has `options` wired or whose `next` is unwired
- wait_for: `success` unwired; `timeout_ticks > 0` with `timeout` unwired; no conditions
- condition node holding a client-reported or wait-only condition (always false outside wait_for) — includes `talked_again`
- quests: no `title`; `not_ready` unwired; `advanced` wired without objectives; only optional objectives; an objective nothing can put into words; `kill`, `hold`, `stash` or `event` outside an objective; rewards behind a line after `quest_end`
- pinned lines: `options` wired; or `auto_continue` 0 and `next` leads directly to another `dialog`
- random output wired past its `weights`
- split with no exits wired; split with >1 exits leading straight to a `dialog`
- merge with nothing wired in; merge `next` unwired
- gate with no `inputs`
- passive_entry inside a group; passive_entry `next` unwired; more than one passive_entry
- input/output pins at root level; group with no pins
- node unreachable via flow edges from any entry / passive_entry (root) or flow input pin (group). Exempt: notes, nodes whose outgoing edges carry booleans, bool pins.
- text Markdown ([Text formatting](#text-formatting-markdown)): a color or size span never closed; a `{/}` closing nothing; a malformed `{#…}` color or `{size:…}`; a size outside 0.5–4; a heading, subtext or `{size:}` in option text, `speaker`, `progress_label` or `message.text` (drawn at normal size). Unclosed `*`/`**` markers are not reported (a literal star is normal text).

`/npcs_ld quests check` and the editor's quest overview look at all dialogs together: quests nothing starts or ends, a step described twice, quests of different dialogs that ask each other in a circle whether they can be taken or handed in, a reputation asked for without a name where no NPC who gives the quest has one, a `quests.json` that can't be read, and names (quests, steps, endings, reputations, levels, dialogs) that do not exist.

Not checked anywhere: unknown `style` ids (client warning at display time only).

## 8. Presentation and style

The per-node `"presentation"` maps to the client's `DialogStyle.PlacementMode`:

| value | behaviour |
|---|---|
| `"screen"` | fixed HUD panel, captures input (blocking) |
| `"world_anchored"` | panel follows the NPC on screen, blocking; downgraded to `screen` when there is no NPC |
| `"in_world"` | billboard above the NPC, player keeps walking, answered by clicking the bubble |
| `"pinned"` | HUD overlay, draws over screens; advance via `auto_continue` or a `wait_for`. With `auto_continue > 0` and a screen open, a left click (consumed, never in the world) first finishes the typing, then continues |

It overrides only `placement.mode` of the resolved style. Resolution order: node `style` → NPC default style → `DialogStyle.DEFAULT_ID` → built-in fallback. Style files are client resources (`assets/<ns>/npc_styles/<name>.json`), with top-level keys `panel` (required), `name`, `text`, `options`, `animation`, `decorations`, `placement`, `bubble`, `progress`.

# Part 2 — Conditions & actions

Every key string is quoted exactly as the codec declares it.

## 0. General rules

**Type dispatch.** `"type"` is decoded with `ResourceLocation.CODEC`; a bare path like `"flag"` becomes `minecraft:flag` and fails with *Unknown condition type*. **Always write the full id.**

**Where they go.** `condition` node: `"condition": {...}`. `wait_for`: `"conditions": [...]` (+ `mode`, `timeout_ticks`, `abandon_radius`, `show_progress`, `progress_label`; legacy single `"condition"` still loads). `action` node: `"actions": [...]`, each entry bare or `{"title": "...", "action": {...}}`.

**Enums** use `Codecs.lowercaseEnum`. Unknown values are a decode error.

**Items / blocks / entities.** A plain string `"minecraft:emerald"` (must exist in the registry) or `"#minecraft:planks"` for a tag (not validated at load). `give_item.item` and `trinkets:give.item` are `holderByNameCodec` — **no `#tag` allowed** there.

**`data` (data components).** Vanilla `DataComponentPatch.CODEC`: `{"minecraft:custom_data": {"quest": "bram"}}`; a `!`-prefixed key means "component removed". Where `match_data` exists, the stack's *whole* component patch must equal `data`.

**Flags.** Per-player `Map<String,String>` in `world/data/npcs_ld/flags.dat`. Values are **always strings**. Numeric ops parse with `Double.parseDouble` (unparseable / unset → 0). `flag` action default value is the string `"true"`.

**Counting conditions** (`CountingCondition`): inside a wait_for the count is snapshotted when the wait arms and passes once `count - baseline >= amount`. Polled every 5 ticks. Outside a wait_for `test()` compares the lifetime total. `show_progress` renders `current / target` for the first counting condition still short.

**Wait-For-only** (`WaitOnlyCondition`): event-fed in-memory counters; `test()` is `false` outside a wait_for (validator warns).

**Parked waits persist.** A session parked in a `wait` / `wait_for` is written to `world/data/npcs_ld/parked.dat` on disconnect, server stop, `/npcs_ld dialog pause`, or when a different NPC's conversation cuts in — and re-armed on join, on `dialog continue`, or the moment the interrupting conversation ends. Records stack per player (newest resumed first, capped at 8, oldest dropped; what a quest does by itself behind `advanced` or `failed` is kept beyond that, and saved with the world even while it is on the screen); a fresh start of a graph drops that graph's parked copies (no double-run of already-satisfied waits). Counting conditions store their *completed amount* (so "3 of 5" survives a restart clearing the in-memory tallies), the remaining `timeout_ticks` freeze while parked, and a record whose group / wait node no longer exists is dropped. One whose dialog file is missing or can't be read is kept until it is back. When a quest has something to say while nothing but a wait is open, the wait steps aside for it and comes back as it was. Nodes are found again **by id** — renaming ids in an edit orphans in-flight records.

**Client-reported** (`ClientCondition`): `key`, `screen_open`, `part_shown`. Shipped to the client inside a wait_for; only one per wait_for (validator ERROR otherwise). Elsewhere always false.

**Placeholders** (server-side; dialog text, `message.text`, `run_command.command`, `progress_label`): `{player}`, `{player_uuid}`, `{npc}`, `{npc_uuid}`, `{x}` `{y}` `{z}`, `{t:some.lang.key}`. Client-side, in dialog text (lines, options, speaker, bubbles, `progress_label`): `{key:key.inventory}`, `{item:minecraft:diamond_sword}` (inline icon). `{item:#minecraft:logs}` names an item tag: the icon cycles through its items once a second; in `message.text` it becomes the tag's name (client translation `tag.item.<ns>.<path>`, else `#id`) with its items on hover; an unknown or empty tag → left as written + validator WARNING (datapack dialogs are judged once the server has bound tags, at startup and after each `/reload`; a tag `/reload` removed counts as unknown). `{item:}` arguments follow `|` in any order and are recognized by shape: `x12` count (drawn after the icon), `light0`–`light15` light level where the item is drawn in the world (speech bubbles, `in_world` dialogs: shaded like its HUD icon at level/15 brightness; unwritten → the resource-pack style's `bubble.item_light` / `placement.item_light`, default 8; in `message.text` no effect + validator WARNING), `64x64` size and `left`/`center`/`right`/`fit` position (make it a block, below); anything else → validator WARNING. Unknown id or malformed placeholder → left as written + validator WARNING. In `message.text` `{item:}` becomes the item's hoverable `[Name]`. `{image:minecraft:item/diamond_sword}` (client-side, dialog text only): an inline texture at line height, as wide as its aspect makes it (at most 128 px); the id is a texture path in which `textures/` and `.png` may be left out (`minecraft:textures/item/diamond_sword.png` is the same); animated textures (`.png.mcmeta`) play; a texture the client's resource packs lack → left as written (the server cannot check textures). `{image:}` arguments: `64x64` size and `left`/`center`/`right`/`fit` position (make it a block, below); anything else, a count included → validator WARNING. Invalid path or malformed placeholder → left as written + validator WARNING; in `message.text` → left as written + validator WARNING. `{player_head}` (client-side, dialog text only; no id): the viewing client's own player face — the skin's 8×8 face (UV 8,8) with the hat layer (UV 40,8) over it — as a square inline image at line height; each viewer sees their own head (in a bubble too), read from their skin at draw time (the default skin until theirs has loaded, or with no player). The server leaves it untouched. Arguments: `64x64` size and `left`/`center`/`right`/`fit` position (make it a block, below; an unsized head block is 16×16); anything else, a count or light included → validator WARNING. Malformed placeholder → left as written + validator WARNING; in `message.text` → left as written + validator WARNING. `{npc_head}` (client-side, dialog text only; no id): the face of the NPC who is talking, drawn and written exactly like `{player_head}` (same UVs, arguments, block size and warnings; chat messages "cannot show NPC heads"), but the same for every viewer. Which NPC: the conversation's NPC (`npcEntityId`) for dialog `text`, options, `speaker`, `progress_label` and the history log; the bubble's own NPC in bubble `text`; the edited NPC in the editor's previews. The client takes the NPC's `skin` and `model` when the text is displayed and carries them in the glyph, so the history log keeps the face after the NPC unloads; the texture is looked up when drawn (the default skin until a `player`/`url` skin has loaded). An NPC with `mob_model` still shows its `skin` setting's face. No NPC (a dialog opened by command, the entity not loaded on the client, an editor without an NPC) → the default skin's (Steve's) face. The server leaves it untouched (`{npc}` is filled, `{npc_head}` is not), in `{t:}` values too. **Blocks:** an `{item:}`, `{image:}`, `{player_head}` or `{npc_head}` with a size and/or position, in wrapped dialog text (dialog `text`, bubble `text`, and the history log), gets a line of its own — line breaks are added around it unless the text already breaks there, and spaces next to it are dropped. Size `WxH` is in the text's unscaled pixels (unwritten: the texture's frame size; items 16×16); position `center` (default), `left`, `right`, or `fit` (width = the text's wrap width, height following the written size's ratio or the texture's aspect); a block wider than the wrap width shrinks proportionally; a block item's count > 1 is drawn at its bottom-right corner. In one-line text (option `text`, `speaker`, `progress_label`) sizes and positions are ignored — drawn inline — + validator WARNING; in `message.text` they have no effect + validator WARNING.

**`{t:...}` lookup order**: `config/npcs_ld/lang/<locale>.json` (wins; reloaded by `/npcs_ld dialogs reload`), then datapack `data/<any_ns>/npc_lang/<locale>.json`; fallback locale `en_us`.

## 1. Vanilla conditions (`npcs_ld:*`)

- `player_health` — `{"min": 0.0, "max": 100.0}` health as % of max, inclusive.
- `advancement` — `{"advancement": "minecraft:story/mine_diamond"}` (required).
- `flag` — `{"key": "bram_quest", "value": "started", "op": "equals"}`. `op`: `is_set`, `equals`, `not_equals`, `greater`, `greater_eq`, `less`, `less_eq`; default `equals` if `value` given else `is_set`. `not_equals` is true when the flag is unset. For the four that compare, a `value` or flag that is `completed` is larger than any number (a quest that is over is past every step); any other word counts as 0.
- `item` — `{"item": "minecraft:carrot", "count": 8, "match_data": false, "data": {}}`; `item` id/`#tag` required, `count` ≥1 default 1.
- `permission` — `{"level": 2}` (0–4, required).
- `time` — `{"from": 13000, "to": 23000}`; ints 0–23999, defaults 0 / 12000; `from > to` wraps midnight.
- `weather` — `{"weather": "rain"}`: `clear` (= not raining), `rain` (raining; **thunder counts**), `thunder`. Default `rain`.
- `biome` — `{"biome": "#minecraft:is_forest"}` id or `#tag` (not validated; bad id → false).
- `dimension` — `{"dimension": "minecraft:the_nether"}` exact match.
- `xp_level` — `{"min": 5, "max": 30}`; defaults 0 / MAX.
- `scoreboard` — `{"objective": "kills", "min": 0, "max": 2147483647}`; `objective` required; `min` default 0, `max` default MAX. Missing score → 0; missing objective → false.
- `equipment` — `{"slot": "head", "item": "#minecraft:freeze_immune_wearables"}`; `slot` one of `mainhand offhand head chest legs feet` (default `mainhand`; unknown or `body` → codec error); `item` id/`#tag` required.
- `talking` — `{"scope": "this_npc"}` or `any_npc`; true while the player has a conversation open.
- `attribute` — `{"attribute": "minecraft:generic.max_health", "min": 20.0, "max": 1.7976931348623157E308}`.
- `menu_open` — `{"menu": "minecraft:crafting"}` (`MenuType` id; omit = any container menu). Server-side only.
- `using_item` — `{"item": "minecraft:bow", "min_ticks": 20}`; `item` optional; `min_ticks` 1–72000 default 1.
- `talked_again` — no fields; wait-for-only (`WaitOnlyCondition`): true once the player re-clicked the conversation's NPC. A click just before the wait arms counts too; the pending click is spent when a wait passes or the next line shows.
- `npc_distance` — `{"min": 0.0, "max": 8.0}` blocks to the NPC (or the conversation anchor).
- `key` — **client-reported** `{"key": "key.inventory", "held_ticks": 1}`; a key-mapping name; `held_ticks` 1–72000 default 1.
- `screen_open` — **client-reported** `{"screen": "inventory"}`; default `""` = any screen. Aliases: `inventory`, `ftbquests:book`, `puffish_skills:screen`; otherwise class full/simple name.
- `part_shown` — **client-reported** `{"part": "eden_ld:hub/page/mail"}`; required, non-blank. A named part of the open VectorLib screen is visible (a page once its tab is opened, a window once it opens). Pairs with a dialog line's `highlight`.
- `block_broken` — **counting** `{"block": "#minecraft:logs", "amount": 5}` (vanilla *blocks mined* stat).
- `entity_killed` — **counting** `{"entity": "#minecraft:skeletons", "amount": 3}`.
- `item_used` — **counting** `{"item": "minecraft:ender_eye", "amount": 1}`.
- `damage_dealt` — **counting, wait-for-only** `{"entity": "minecraft:zombie", "hp": 20}`; `entity` optional; `hp` 1–100000000 required (after armor; tallied in tenths).
- `reputation` — `{"reputation": "world:smith", "level": "trusted", "below": "honored", "min": 0, "max": 500}`; all optional: at least `level`, not yet `below`, and `min`–`max` points. Without `reputation` it is the one of the NPC being talked to. An unknown reputation or level never passes.
- `quest` — `{"quest": "lost_iron", "state": "ready", "step": 2, "outcome": "mayor", "objective": "thieves"}`; `quest` required; `state`: `any` (default), `available`, `locked`, `active`, `ready` (can be handed in), `completed`, `failed`; `step` = exactly in it, `outcome` = completed with that ending, `objective` = the objective with that `id` was done.
- `near` — `{"at": {"x": 10, "y": 64, "z": -3, "radius": 8}}` the player is at a target ([Part 4](#part-4--quests-and-reputation)).
- `kill` — **quest objectives only** `{"entity": "#minecraft:illager", "amount": 3, "weapon": "minecraft:bow", "at": <target>, "distance": 30.0, "time": "night", "one_life": false}`; all optional; `entity`/`weapon` id or `#tag`; `at` = where the player stands; `distance` 0–512 blocks at least; `time`: `any` (default), `day`, `night`; `one_life` = a death starts the count anew.
- `hold` — **quest objectives only** `{"at": <target>, "seconds": 30, "reset": false}`; `seconds` 1–36000; `reset` = leaving starts it anew, otherwise it only stands still.
- `stash` — **quest objectives only** `{"at": <target>, "item": "minecraft:map", "count": 1, "match_data": false, "data": {}, "seconds": 3}`: crouch there with the items for `seconds` (1–600), and they are gone. No block is touched.
- `event` — **quest objectives only** `{"event": "bridge_repaired", "amount": 1}`: told by the `quest_event` action, `/npcs_ld quests event`, or `Quests.event` from another mod.

## 2. Vanilla actions (`npcs_ld:*`)

- `run_command` — `{"command": "give {player} minecraft:apple", "run_as": "npc", "permission_level": 2}`; no leading `/`; `run_as`: `npc` (default), `player`, `server`; level 0–4 default 2.
- `give_item` — `{"item": "minecraft:golden_carrot", "count": 3, "data": {}, "power_level": 0}`; item id only (no tags); `count` 1–6400; `power_level` only with Dungeon Difficulty.
- `close_dialog` — no fields.
- `open_dialog` — `{"dialog": "npcs_ld:example_farmer"}` switches to another graph.
- `play_sound` — `{"sound": "minecraft:entity.villager.yes", "volume": 1.0, "pitch": 1.0, "at": "npc", "hearers": "everyone"}`.
- `set_pose` — `{"pose": "sitting", "data": {...NpcPose...}}`; `pose`: `standing`, `sitting`, `custom` keep current rotations; **any other string** = a saved pose name and applies `data` wholesale.
- `teleport` — `{"target": "player", "x": 100.5, "y": 64.0, "z": -20.5}`; same dimension only.
- `xp` — `{"amount": 5, "unit": "levels"}`; `unit`: `points` (default) | `levels`; negative takes.
- `clear_item` (alias `take_item`) — `{"item": "minecraft:carrot", "count": 8, "match_data": false, "data": {}, "to": "destroy"}`; `to`: `destroy` | `drop`.
- `message` — `{"text": "Well **done**, {player}!", "display": "actionbar"}`; `display`: `chat` (default) | `actionbar` | `title`. Sent to the client, which resolves `{t:}` keys the server doesn't know from its own lang files (an `{item:}` in such a value becomes the item's hoverable `[Name]` there) and drops headings/sizes (normal size + WARNING).
- `advancement` — `{"advancement": "minecraft:story/root", "revoke": false}`.
- `flag` — `{"op": "set", "key": "bram_quest", "value": "started"}`; `op`: `set` (default), `add`, `subtract`, `clear`; `value` default `"true"`. `add` and `subtract` leave a flag that is `completed` or `failed` as it is.
- `close_screen` — closes the player's current client screen, never the dialog.
- `heal` — `{"mode": "heal", "percent": 50.0, "of": "max_hp"}`; `mode`: `heal` | `damage`; `of`: `max_hp` | `current_hp`.
- `reputation` — `{"reputation": "world:smith", "op": "add", "amount": 25, "ties": true}`; `op`: `add` (default) | `set`; `amount` required, may be negative; without `reputation` it is the NPC's own; `ties: false` keeps friends and rivals out of it.
- `quest` — `{"quest": "lost_iron", "op": "take"}`; `op`: `take` (default; only if it can be taken), `fail`, `forget` (as if never heard of).
- `quest_deliver` — `{"quest": "lost_iron"}` takes what the player has of what the step's `hand_in` objectives still want.
- `quest_event` — `{"event": "bridge_repaired", "amount": 1}` counts for the `event` objectives of this player.

## 3. Compat (registered only when the mod is present)

- **BusyLib** `busylib:busy` — `{"busy": true, "reason": "duels_ld:duel"}`.
- **Combat Roll** — condition `combat_roll:roll` (**counting, wait-for-only**, `amount`) — rolls the player really makes (Combat Roll's server roll event), counted from when the wait starts; a key press that doesn't roll (cooldown, mid-air) never counts.
- **Dungeon Difficulty** — no types; enables `give_item.power_level`.
- **FTB Quests** — conditions `ftbquests:quest` / `task` (`{"quest"|"task": "<hex>", "state": "completed"|"started"|"available"}`), `reward_claimed` (`{"scope": "reward"|"quest", "code": "<hex>"}`); actions `complete` / `reset` (`{"target": "quest"|"task"|"chapter", "code"}` — `chapter` completes/resets every quest in it), `claim_reward` (`{"code"}`), `open_book` (`{"quest": ""}`). Also FTB task type `npcs_ld:talk_to_npc`.
- **Open Parties & Claims** — conditions `openpartiesandclaims:in_claim` (`whose`: `any`, `own`, `party`, `ally`, `server`, `wilderness`), `claim_count` (**counting**, `amount`, `forceload`), `chunks_claimed` (**counting, wait-for-only**, `amount`); actions `bonus_claims` (`claims`, `forceloads` deltas), `unclaim_all` (`dimension`, `""` = all).
- **Pufferfish Skills** — conditions `puffish_skills:skill` (`category`, `skill`, `unlocked` default true), `category` (`category`), `points` (`category`, `kind`: `left`|`total`|`spent`|`level`|`xp`, `min` default 0, `max` default MAX); actions `set_skill` (`category`, `skill`, `unlock`), `give` (`category`, `unit`: `points`|`xp`|`percent_of_level`, `amount` double), `category` (`category` optional, `op`: `unlock`|`lock`|`reset_skills`|`open_screen`).
- **Spell Engine** — conditions `spell_engine:has_spell` (`spells`, `where`: `any`|`held`|`spell_book`, `match`: `any`|`all`|`at_least`, `required`), `spell_count` (**counting**, `where`, `amount`), `cast_spell` (**counting, wait-for-only**, `spells`, `amount`), `bind_spell` (**counting, wait-for-only**, `spells`, `pool` `""` = any, `complete` default false, `amount`; Spell Engine 1.10.7+ — counts binds at the Spell Binding Table only, the level-up choice screen never counts); action `set_spell` (`spells`, `where` default `spell_book`, `add` default true).
- **Waystones** — conditions `waystones:activated` (`name`, `""` = any), `activated_count` (**counting**, `amount`), `teleported` (**counting, wait-for-only**, `name`, `amount`); actions `activate` (`name`, `activate` default true), `warp` (`name`, `free` default true). `name` is the waystone's name in any case, its position `"120 64 -8"`, or its UUID. Players can give theirs any name, so of several with the same one an action takes a global waystone first, then one without an owner, then the nearest; the position is the sure way.
- **Economy_LD** (Fabric only) — condition `economy_ld:balance` `{"min": 0, "max": 9223372036854775807}`: longs, `min` default 0, `max` default `Long.MAX_VALUE` (unbounded when omitted; `"max": 0` means "at most 0"); unknown/uncached balance → false. `bought` (**counting, wait-for-only**, `item` optional, `amount`). Action `economy_ld:balance` `{"op": "give"|"take"|"set", "amount": 100}` (`take` with insufficient funds does nothing but leave a line in the server's log). What a dialog is taking counts as gone at once, so a `balance` condition asked right after it is right.
- **Trinkets** (Fabric only) — slot spec `"hand/ring"`, `"ring"`, `"hand"`, `""` = everything. Condition `trinkets:equipped` (`slot`, `item` optional, `count`, `match_data`, `data`); actions `give` (`item` id only, `slot`, `count` 1–99, `data`), `clear` (`slot`, `item` optional, `to`: `destroy`|`inventory`|`drop`), `modify_slots` (`slot` required, `key` default `"dialog"`, `amount` -100..100 default 1).

## 4. Summary

**Counting (progress-capable):** `npcs_ld:block_broken`, `entity_killed`, `item_used`, `damage_dealt`*, `openpartiesandclaims:claim_count`, `chunks_claimed`*, `spell_engine:spell_count`, `cast_spell`*, `bind_spell`*, `combat_roll:roll`*, `waystones:activated_count`, `teleported`*, `economy_ld:bought`*.
**Wait-For-only** (`*` above, plus `npcs_ld:talked_again`).
**Client-reported:** `npcs_ld:key`, `npcs_ld:screen_open`, `npcs_ld:part_shown`.

## 5. Gotchas

1. Bare type ids (`"flag"`) do **not** work — use `npcs_ld:flag`.
2. `flag` values are strings; `"value": 5` (a JSON number) is a decode error — write `"5"`. `not_equals` is true for an unset flag.
3. `give_item.item` / `trinkets:give.item` reject `#tags`; every other item field accepts them.
4. `match_data` compares the *entire* component patch for equality — a damaged/enchanted stack won't match.
5. `weather: "clear"` is `!isRaining()`; `"rain"` is also true during thunder ("rain but not thunder" cannot be expressed).
6. `set_pose.pose` values other than `standing|sitting|custom` are treated as a saved-pose name and apply `data` wholesale.
7. `damage_dealt.hp` is whole HP in JSON; internal tally is tenths.
8. `message.text` accepts a Markdown string or a full JSON text component (inside which strings are plain text); `progress_label` is a Markdown string; `run_command.command` is a plain string (`{t:}` values are stripped of formatting there).
9. A wait containing any counting or client condition always arms (never pre-passes).

# Part 3 — NPC presets, NpcData, poses, commands

All formats are Mojang Codecs → plain JSON; unknown keys are ignored on read and dropped on write.

## 1. Preset file (`NpcPreset`)

```json
{
  "comment": "free text, optional",
  "npc": { ...NpcData... },
  "dialogs": { "world:bram": { ...DialogGraph... } }
}
```

| Key | Type | Required | Default | Notes |
|---|---|---|---|---|
| `npc` | NpcData object | **yes** | – | Every sub-key optional; `"npc": {}` is a valid default NPC. |
| `dialogs` | map `ResourceLocation → DialogGraph` | no | `{}` | Keys are full dialog ids. |
| `comment` | string | no | absent | Ignored by the game. In-game writers author none, but `NpcPresets.save` keeps the existing file's comment when re-exporting over it. |

### Sources and names

| # | Location | Preset name | Notes |
|---|---|---|---|
| 1 | datapack / mod jar: `data/<ns>/npc_presets/**/*.json` | `<ns>:sub/name` | read-only, reloaded by `/reload` |
| 2 | instance: `config/npcs_ld/presets/**/*.json` | `sub/name` | |
| 3 | world: `<world>/data/npcs_ld/presets/**/*.json` | `sub/name` | overrides config |

Resolution: a **local** file with that exact name wins; otherwise the name is parsed as a ResourceLocation and looked up among datapack presets. Local files are read leniently. Saved file names are sanitised: lowercase, any char not in `[a-z0-9_./-]` → `_`. Because the commands take a `ResourceLocation` argument, local names typed in commands must be lowercase `[a-z0-9/._-]`.

### Embedding and spawn

- **Export** (`/npcs_ld npc export`): takes the live NPC's `NpcData`, inlines its `dialog` graph and, transitively, every graph referenced by an `open_dialog` action (groups included). Only *loaded* graphs are inlined.
- **Editor ≡ → NPC preset…**: same, using the graph currently in the editor, sets `npc.dialog` to that id, always writes to the **world** folder. Refused when the graph has validator errors.
- **Spawn** (`NpcPresets.resolveForSpawn`): `world:`/`config:` dialogs are written to their folder; any other namespace is **redirected to `world:<path>`**. Both the NPC's `dialog` pointer **and every `open_dialog` target inside the bundled graphs** are rewritten with the same map, so a chain spawned from a datapack keeps working after the datapack is removed.
- Presets with `"dialogs": {}` just point at an existing dialog id.

### Not in a preset

Equipment items (vanilla `ArmorItems`/`HandItems` NBT — presets carry only `hidden_equipment` flags; use `/item replace entity <npc> armor.head with …` or the editor), position/rotation, health, UUID.

## 2. `NpcData`

```json
{
  "name": "{#ffaa00}Bram{/}", "name_visible": true,
  "skin": { "type": "default", "name": "sunny" }, "model": "auto",
  "pose": { "kind": "standing" }, "dialog": "world:bram", "style": "npcs_ld:parchment",
  "invulnerable": true, "scale": 1.0, "no_gravity": false, "silent": false,
  "hidden_equipment": ["offhand"], "mob_model": "minecraft:villager"
}
```

| Key | Type | Default | Notes |
|---|---|---|---|
| `name` | Markdown string or text-component JSON | `"NPC"` | Also the entity's CustomName, with headings and sizes dropped (name tags draw normal size). |
| `name_visible` | bool | `true` | |
| `skin` | `{"type":"default","name":"steve"}` \| `{"type":"player","name":"Notch"}` \| `{"type":"url","url":"https://…/skin.png"}` | default steve | Bundled names: `steve alex ari efe kai makena noor sunny zuri`. A `default` name with a namespace is a texture of a mod or resource pack, by the path rules of `{image:}`: `my_pack:npc/baker` = `assets/my_pack/textures/npc/baker.png` (missing → Steve; `model: auto` → classic). |
| `model` | `auto` \| `classic` \| `slim` | `auto` | |
| `pose` | NpcPose (§3) | `{"kind":"standing"}` | Player model only. |
| `dialog` | ResourceLocation | absent | Absent → `npcs_ld:placeholder` on interact. |
| `style` | ResourceLocation | absent | Bundled: `npcs_ld:default`, `holo`, `parchment`, `pinned`. |
| `invulnerable` | bool | `true` | |
| `scale` | float 0.1–10 | `1.0` | Sets the vanilla **`minecraft:generic.scale`** attribute on the entity, so hitbox, eye height, name tag and rendering all follow it. |
| `no_gravity` / `silent` | bool | `false` | |
| `hidden_equipment` | list of slots | `[]` | `head chest legs feet mainhand offhand`; `body` and unknown names are codec errors. Items stay on the entity. |
| `mob_model` | ResourceLocation | absent | Render as this living entity type; equipment, rotation and scale carry over. |
| `reputation` | ResourceLocation | absent | Whose regard this NPC speaks for ([Part 4](#part-4--quests-and-reputation)). Absent: conversations with it change and ask nothing of the kind by themselves. |
| `visible_when` | list of conditions | `[]` | It is there only for players all of them hold for: the others neither see nor can click it. Operators in creative see everybody. A condition that can't be read, because its mod is missing for instance, is not asked, is kept as it is, and works again once the mod is back. |

Not in NpcData: attributes other than scale (health 20, speed 0.25, knockback resistance 1 fixed), AI, equipment items.

## 3. Pose (`NpcPose`) — same in `npc.pose` and `config/npcs_ld/poses/<name>.json`

```json
{ "kind": "custom", "rotations": { "right_arm": [0.0, 0.0, 90.0] }, "positions": {}, "scales": {}, "hidden": ["left_leg"] }
```

`kind`: `standing` | `sitting` | `custom` (default `standing`). `rotations` (degrees), `positions` (pivot offsets in model pixels), `scales` (multipliers) are maps part → `[x,y,z]` and are **only applied when `kind` is `custom`** (kept but ignored otherwise). `hidden` applies in every kind. Parts: `head body right_arm left_arm right_leg left_leg`. Sitting baseline: `right_arm/left_arm [-36,0,0]`, `right_leg [-81,18,4.5]`, `left_leg [-81,-18,-4.5]`.

## 4. Commands (all under `/npcs_ld`; all but `journal` require op level 2)

```
/npcs_ld npc spawn                                   default NPC 2 blocks ahead of the player, facing them
/npcs_ld npc spawn <name…>                           greedy string, parsed as Markdown
/npcs_ld npc spawn preset <preset>                   ResourceLocation arg: npcs_ld_example:guide or quests/mayor, unquoted
/npcs_ld npc set <npc> name <name…>                  greedy string, parsed as Markdown: Bob or {#ffaa00}**Bob**{/}
/npcs_ld npc set <npc> skin default <name> | player <playername> | url <url…>
/npcs_ld npc set <npc> model auto|classic|slim
/npcs_ld npc set <npc> dialog <id> | none
/npcs_ld npc set <npc> style <id> | none
/npcs_ld npc set <npc> reputation <id> | none
/npcs_ld npc set <npc> visible_when always | <conditions>  one condition or a list, as JSON
/npcs_ld npc find [text]                             where NPCs stand; looks in names, dialogs, reputations
/npcs_ld npc set <npc> invulnerable|namevisible true|false
/npcs_ld npc set <npc> scale <0.1..10>
/npcs_ld npc export <npc> <preset> [world]           ResourceLocation arg (subfolders OK); default → config, `world` → world folder
/npcs_ld npc presets                                 names from all sources
/npcs_ld npc remove <npc>
/npcs_ld dialogs list | validate <id> | dump <id> | reload
/npcs_ld editor <id>
/npcs_ld talk <id> [player]
/npcs_ld flags list [player] | set <player> <key> <value…> | clear <player> <key> | reset <player>
/npcs_ld journal                                     every player: opens their own quest journal
/npcs_ld quests list | check | reload | info <quest> [player]
/npcs_ld quests take|fail|forget <players> <quest>   take: whatever the quest requires
/npcs_ld quests step <players> <quest> <step>
/npcs_ld quests complete <players> <quest> [ending]  without the dialog's rewards
/npcs_ld quests event <players> <event> [times]
/npcs_ld quests settings [key] [value]               quests.json by its keys: rules.ties, shown.available…
/npcs_ld quests editor                               the overview of quests, reputations and settings
/npcs_ld reputation list [player] | get <player> <id> | reload
/npcs_ld reputation add|set <players> <id> <points>  | clear <players> <id>
```

No command exists for poses (removed — use the pose editor or the `set_pose` action), `no_gravity`, `silent`, `hidden_equipment`, `mob_model`, or equipment items — editor or `/data modify entity <npc> NpcData.<key> set value …` only. Interaction: right-click = talk; crouch + right-click (op 2) or the `npcs_ld:npc_wand` = editor. Entity id `npcs_ld:npc` (NBT key `NpcData`); items `npcs_ld:npc_spawn_egg`, `npcs_ld:npc_wand`.

# Part 4 — Quests and reputation

The quest nodes are in Part 1 §5, the conditions and actions in Part 2. A worked example is in `docs/examples/datapack`: the smith's quest `lost_iron`, which may also be handed to the mayor, the smith's rival.

## 1. Objective

```json
{ "condition": { "type": "npcs_ld:item", "item": "minecraft:iron_ingot", "count": 8 },
  "text": "Bring the iron", "id": "iron", "optional": false, "hidden": false, "hand_in": false, "target": { "dialog": "world:smith" } }
```

- `condition` (required) — any condition that makes sense outside a conversation (not `talking`, `talked_again`, `npc_distance`, `key`, `screen_open`, `part_shown`). Counting ones show their count, from the moment the step begins (`item` counts what the player has).
- `text` — left out, it is made up from the condition ("Bring: 8 × Iron Ingot") in the player's language.
- `id` — for `quest` conditions to ask after it. `optional` — not waited for. `hidden` — not listed until done.
- `hand_in` — for `item`: given away bit by bit, with `quest_deliver` or at the end, and what was given stays given. In a step with `advanced` wired only what was given counts; in the last one, what the player carries does too. In a step of `mode` `"any"`, `quest_deliver` hands over for one objective: one the player can finish now, else the one furthest along; nothing when another is done already and none can be finished.
  Of an `optional` one, the end takes either all that is still wanted or nothing.
- Once done, an objective stays done, except `item` without `hand_in` and `flag`.
- **Editing a quest players are in:** each objective keeps its count when others are added, removed or moved, and when only its own amount changes; one that asks for something else begins at nothing. While a dialog file can't be read, or a node of it only in part, its steps stand still and keep their counts. A player whose step was taken out goes back to the next lower one.

## 2. Target

One of: `{"x": 10.5, "y": 64, "z": -3, "dimension": "minecraft:the_nether"}` (`dimension` default overworld), `{"npc": "<uuid>"}`, `{"dialog": "world:smith"}` (whichever NPC speaks that dialog; the nearest of several). `radius` (0.5–1024, default 4) is how near counts as being there.

## 3. Reputation files

`data/<ns>/npc_reputations/<name>.json` → `<ns>:<name>`, `config/npcs_ld/reputations/**` → `config:…`, `<world>/data/npcs_ld/reputations/**` → `world:…`. An NPC belongs to one through `NpcData.reputation`.

```json
{ "title": "The smith", "description": "Everybody at the forge.", "icon": "minecraft:anvil", "min": -1000, "max": 1000, "start": 0,
  "levels": [ { "id": "cold", "at": -1000, "title": "Cold", "color": "#d9534f" }, { "id": "warm", "at": 100, "title": "Warm", "color": "#7fc97f" } ],
  "ties": [ { "reputation": "world:mayor", "share": -0.5 } ], "show": "known", "numbers": true }
```

- `title` required, the rest optional. `levels` default to `hostile` −1000, `wary` −300, `neutral` −50, `known` 150, `trusted` 450, `honored` 800.
- `ties`: that share of every change here is added there. Below zero is a **rival**, offended by what this one gains (its losses don't please it); above zero a **friend**, who shares both. One step only.
- `show`: `known` (in the journal once the player spoke to one of them, or the number changed), `always`, `never`. `numbers: false` shows the level alone.

## 4. `config/npcs_ld/quests.json`

The server's switches; a missing key keeps the value below, a missing file is the same as this one. The editor's **Quest settings** writes it. A file that can't be read changes nothing: the settings from before stay, and if there are none (the server has just started) quests and reputation stand still until it is put right, so that nothing a server switched off comes on by a missing comma. Operators are told as they join. Saving from the editor or by command keeps such a file as `quests.json.broken`.

```json
{ "quests": true, "reputation": true,
  "rules": { "ties": true, "time_limits": true, "fail_on_death": true, "closes": true, "repeats": true },
  "shown": { "journal": true, "available": true, "failed": true, "recipients": true, "consequences": "direction", "option_hints": true, "notices": true, "distances": true, "map": "next" },
  "npc_visibility": true, "share_kills": 0 }
```

`shown.consequences`, when present, takes the place of what each quest says. `shown.map` is what the journal's map tells of quests the player has not come to: `"off"` = no map, `"known"` = only the quests in the journal anyway, `"next"` = those right after them too, as `???`, `"all"` = every quest by its name. The map is a page of the journal once some quest comes `after` another. `share_kills` is a radius in blocks within which players share a kill; it holds for `kill` objectives, not for `entity_killed`, which reads the player's own statistics. `npc_visibility: false` shows every NPC to everybody whatever its `visible_when`.

## 5. Templates

`data/<ns>/quest_templates/<name>.json` and `config/npcs_ld/quest_templates/**`: `{"title": …, "description": …, "quest": "new_quest", "graph": <DialogGraph>}`. The editor puts the graph's nodes into the open dialog and `quest` is replaced by the author's id.
