# Plan: flag quests — quest nodes, background checkpoints, NPC visibility and the journal

**Status:** draft for owner review, 2026-09-17. This replaces the earlier plan, which built quests as a separate
model (quest-line files, quest-owned talks, topic menus and a phase store). The owner rejected that as "flags with
extra steps", since their tutorial already runs phases on a numeric flag.

**In short.** A quest is a **flag**, and its phases are **numbers**. Dialogs stay exactly as they are written
today, with three new nodes in a **Quest** group of the editor palette:

- **Quest start** names the quest (title, category, description) and sets its flag to `1`.
- **Checkpoint** sets the flag to its number and describes that step for the journal: the objective, where to
  go, and optionally *advance when*. The server checks that condition in the background, even with no
  conversation open, and follows the checkpoint's **advanced** wire when it passes.
- **Quest end** sets the flag to `completed` and runs what is wired to its exit. `give_item` actions there show
  in the journal as rewards.

On top of that:

- Every placed NPC gets a **visible when** condition, checked per player. A hidden NPC is never sent to that
  player, so the same person can "move" by hiding one NPC and showing another.
- A Genshin-layout parchment **journal** and a **HUD tracker** read the flags through the quest nodes the server
  found in the loaded dialogs.

---

## Owner decisions (2026-09-17)

1. **Flags are the quest state.** The quest id is the flag key, and phases are numbers (`+1` with the existing
   `add` op, `>= 3` for "past step 3"). There is no separate quest file; dialogs of one quest go in a subfolder
   (`world:carrots/bram_home`, `world:carrots/bram_field`).
2. **Quest nodes in the dialog graph editor:** Quest start, Checkpoint and Quest end, as a new palette group.
3. **Background progress follows wires.** When a checkpoint's *advance when* passes, the server walks its
   `advanced` wire with no conversation open.
4. **Background chains may start conversations:** pinned lines appear at once. Normal blocking dialogs are also
   allowed ("an NPC appears from nowhere, stops the player and talks"); they wait until the player has no other
   screen open.
5. **Rewards are dialog actions after Quest end's exit.** The journal previews the `give_item` ones, and effect
   actions can be previewed later.
6. **Visible when** on each placed NPC, per player.
7. **Journal and tracker** with the Genshin layout in parchment. FTB Quests stays the progression book.

Standing rules:
- No backward-compatibility shims.
- American English.
- VectorLib changes are proposals that need owner approval.
- Fabric first, both loaders working.
- Everything serialized is a Mojang Codec with clean `DataResult` errors.
- The validator never throws, and ERRORs block editor saves.
- `docs/FORMAT.md` matches the codecs.
- README is prose-first.
- Every behavior change gets a CHANGELOG `## Unreleased` entry.
- Server code never loads `client/`.
- Every payload is registered in `NpcsLdFabric`, `NpcsLdFabricClient`, `NpcsLdNeoForge.registerPayloads` and
  `NeoForgeClientPayloads`.
- `./gradlew build` runs before any stage is reported done.

---

## 0. Facts this plan relies on

| Fact | Where | Consequence |
|---|---|---|
| `FlagOpAction` has `set`, `add`, `subtract` and `clear`. `FlagCondition` has `is_set`, `equals`, `not_equals`, `greater`, `greater_eq`, `less` and `less_eq`, and its `num()` turns any non-number into `0`. | `dialog/action/FlagOpAction.java`, `dialog/condition/FlagCondition.java:53-57` | Numeric phases work today. A `completed` value would read as `0`, so `>= 3` would turn false once a quest is done (§2.5). |
| Flags live in `PlayerFlagsData` (SavedData, `Map<UUID, Map<String,String>>`). The `forPlayer` view has `get`, `set`, `clear` and `view`, with no listeners. | `dialog/PlayerFlagsData.java:77-90` | Add a change listener list for visibility and journal updates (§5.3, §6). |
| `DialogContext` needs `player`, `npc`, `flags`, `runCommand`, `closeDialog` and `openDialog`. `AmbientContext` implements them read-only: commands and dialog opens do nothing. | `dialog/DialogContext.java`, `dialog/runtime/AmbientContext.java` | Background walks need a context that runs actions (`QuestContext`, §4.4). Visibility checks can use `AmbientContext`. |
| `DialogSessions.open(player, npc, graphId)` always starts at the graph's entry. `restoreParked` can rebuild a frame stack from group ids and a node id. | `dialog/runtime/DialogSessions.java:36`, `DialogSession.java:659` | Add `openAt` so a background chain can open a conversation at a specific node (§4.5). |
| No condition checks distance to coordinates. `item` has `count`. | `dialog/condition/ConditionTypes.java`, `ItemCondition.java:35` | Add `npcs_ld:near` (§2.6). "Collect 8 carrots" is `item` with `count: 8`. |
| `NodeFactory.PALETTE` is one flat list of `Entry(label, type, color)`. | `client/editor/NodeFactory.java:21-40` | `Entry` gains a group; the add-node menu shows a **Quest** section (§8.1). |
| `ServerChunkCache.move(ServerPlayer)` is public. It runs `TrackedEntity.updatePlayer` for every tracked entity, and `updatePlayer` pairs only when `Entity.broadcastToPlayer(player)` is true. Vanilla also calls it on almost every movement packet. | 1.21.1 jar (`javap`) | Per-player NPC visibility needs no mixin or access widener; a refresh is one `move(player)` call. `broadcastToPlayer` is a hot path (§5.2). |
| `PlayerList.respawn` builds a new `ServerPlayer` after death and when leaving the End. | jar | Nothing in the quest runtime holds a `ServerPlayer` across ticks. It looks players up by UUID, as `DialogSession.player()` now does. |
| `NpcEntity.decode` falls back to `NpcData.DEFAULT` when parsing fails. `NpcData` has 13 codec fields. `isPushable()` is false and `doPush` is empty. | `npc/NpcEntity.java`, `npc/NpcData.java` | `visible_when` must decode leniently, or one bad condition would reset the whole NPC (§5.1). |
| FTB Quests' journal key is unbound by default. JourneyMap's fullscreen map defaults to `J`. | FTB jar, JourneyMap defaults | The journal key default is an open question (OQ4). |
| `FormatDocTest` slices `FORMAT.md` by literal headings (`## 5. Node types`, `## 1. Vanilla conditions`, `## 2. Vanilla actions`, `## 3. Compat`, `### Common node keys`). `QuestConditionsCodecTest` already exists. | tests | The new node and condition types go into the existing sections. New test classes use other names. |
| `vectorlib_min_version=0.2.4`, while the journal wants `Label`/`Button` `tooltipWhenCut` from 0.2.5. | `gradle.properties` | Raise the min version to 0.2.5 in the journal stage. |

---

## 1. Walkthrough: Bram's carrots

```
world:carrots/bram_home   village Bram · visible when carrots ≠ 4
  entry routing (unchanged flag conditions):
    carrots = completed → "Thanks for your help before."
    carrots is set      → "The field is behind my house."   (a reminder)
    otherwise           → greet
  greet → "Can you help me collect carrots?" → [Yes]
    → ◆ Quest start  carrots · "Carrots for Bram" · world · objective "Listen to Bram"      (carrots = 1)
    → pinned "You can find the field behind my house." (auto_continue 100)
    → ◆ Checkpoint 2  "Go to the field behind Bram's house" · target x y z                   (carrots = 2)
          advance when: near x y z (6 blocks)
          └ advanced → ◆ Checkpoint 3  "Collect 8 carrots" · 0/8                              (carrots = 3)
                          advance when: item minecraft:carrot × 8
                          └ advanced → ◆ Checkpoint 4  "Bring the carrots to Bram" · target field Bram   (carrots = 4)

world:carrots/bram_field  field Bram · visible when carrots = 4
  entry → "Thank you for your help!" → Action: clear 8 carrots
    → ◆ Quest end  carrots                                                                   (carrots = completed)
          └ exit → Action: give_item emerald × 3        ← shown as the quest's rewards
    → "See you back at the house."
```

What the player sees:

1. **Accepts the quest.** The journal gets "Carrots for Bram" with a "new" badge, and the tracker shows "Listen to
   Bram". The pinned line plays, and checkpoint 2 moves the tracker to "Go to the field behind Bram's house ·
   42 m", with a marker in the world.
2. **Reaches the field.** Within about a second the tracker shows "Collect 8 carrots 0/8" and counts up as
   carrots enter the inventory.
3. **Has 8 carrots.** "Bring the carrots to Bram". Village Bram disappears for this player and field Bram
   appears; the tracker points at him.
4. **Talks to field Bram.** Quest end sets `completed`, grants the emeralds, and the journal moves the quest to
   Completed. Field Bram's `visible_when` is now false; he stays visible until the conversation ends, then
   disappears, and village Bram is back with "Thanks for your help before."

No other player's world changes. Each player sees the Bram that matches their own flag.

---

## 2. Quest nodes

All three are ordinary `DialogGraph` node types in `NodeTypes`, so they work anywhere a dialog node works,
including inside groups. They share these optional **step fields**:

| key | type | default | meaning |
|---|---|---|---|
| `objective` | Markdown string, one line (headings and sizes draw at normal size, WARNING) | `""` | The journal and tracker text for this step |
| `location` | Markdown string, one line | `""` | Journal location line ("Bram's farm") |
| `description` | Markdown string | `""` | Journal description; on a checkpoint it replaces the quest's description while that step is current |
| `target` | target object (§2.4) | none | Where the tracker and marker point |
| `conditions` | list of condition objects | `[]` | **advance when**: the background check (§4); empty means only dialogs move this step on |
| `mode` | `"all"` \| `"any"` | `"all"` | How `conditions` combine, as in `wait_for` |
| `show_progress` | bool | `true` | Show the first counting condition as `3 / 8` in the journal and tracker |
| `progress_label` | Markdown string, one line | `""` | Label before the numbers ("Carrots") |

The key names match `wait_for` on purpose: the same condition list editor and the same counting rules.

### 2.1 Quest start — `npcs_ld:quest_start`

| key | type | required | default |
|---|---|---|---|
| `quest` | quest id: `[a-z0-9_.-]`, 1..64 | yes | — |
| `title` | Markdown string, one line | yes | — |
| `category` | category id (§6.1) | no | `"side"` |
| `chain` | Markdown string, one line | no | `""` (not in a chain) |
| step fields | | | step 1 |

**Ports:** in `in`; out `out` (continues at once), `advanced` (fires later, in the background).

**When walked:** sets flag `quest` to `1` when the flag is unset, or when `restart` is true (see the next
paragraph). If the flag already holds a number or `completed` and `restart` is false, it leaves the flag alone
(an INFO in the log) and still continues through `out`, so replaying an old conversation never resets a quest.

| key | type | required | default |
|---|---|---|---|
| `restart` | bool | no | `false`: `true` sets `1` even over progress or `completed` (repeatable quests) |

```json
{
  "id": "start",
  "type": "npcs_ld:quest_start",
  "quest": "carrots",
  "title": "{t:quest.carrots.title}",
  "category": "world",
  "chain": "{t:quest.chain.village_tales}",
  "description": "{t:quest.carrots.description}",
  "objective": "{t:quest.carrots.1}",
  "location": "{t:quest.carrots.location}",
  "target": { "npc": "5a3b0a61-1c1e-4a5f-9d2e-000000000042" }
}
```

### 2.2 Checkpoint — `npcs_ld:checkpoint`

| key | type | required | default |
|---|---|---|---|
| `quest` | quest id | yes | — |
| `value` | int 1..9999 | yes | — |
| `only_forward` | bool | no | `true` |
| step fields | | | |

**Ports:** in `in`; out `out`, `advanced`.

**When walked:** sets flag `quest` to `value`, then continues through `out`.
- With `only_forward` (the default), it does nothing when the flag already holds a larger number or
  `completed`. A player who replays an earlier conversation never loses progress.
- With `only_forward: false`, it always sets the value, for deliberate "go back" branches.

```json
{
  "id": "cp_field",
  "type": "npcs_ld:checkpoint",
  "quest": "carrots",
  "value": 2,
  "objective": "{t:quest.carrots.2}",
  "target": { "x": 120, "y": 64, "z": -300, "dimension": "minecraft:overworld", "radius": 6 },
  "conditions": [ { "type": "npcs_ld:near", "x": 120, "y": 64, "z": -300, "radius": 6 } ]
}
```

Edge for the background chain:
`{ "from": "cp_field", "from_port": "advanced", "to": "cp_collect" }`.

### 2.3 Quest end — `npcs_ld:quest_end`

| key | type | required | default |
|---|---|---|---|
| `quest` | quest id | yes | — |

**Ports:** in `in`; out `exit`.

**When walked:** if the flag is not already `completed`, it sets `completed` and continues through `exit`. If
the flag is already `completed`, the walk stops at this node (logged), so the rewards after `exit` can never be
granted twice. A repeatable quest resets through a Quest start with `restart: true`, which sets the flag back to
`1`.

**Rewards preview:** starting at `exit`, the server follows single wires through `action` nodes only (stopping
at the first other node or a fork) and collects each `npcs_ld:give_item` entry (item, count and data).
- The journal shows these as reward cards.
- Other action types are ignored for now; effect actions can join the preview later.
- Dungeon Difficulty scales items when they are granted, so the preview shows the unscaled item.

### 2.4 Targets

A target is one of:

| shape | meaning |
|---|---|
| `{ "x": 120, "y": 64, "z": -300, "dimension": "minecraft:overworld", "radius": 6 }` | a position. `dimension` defaults to the player's current one; `radius` (default 4) is where the tracker says "here" and hides the marker |
| `{ "npc": "<uuid>", "radius": 4 }` | a placed NPC. The live entity when loaded, otherwise its last known position (§5.6) |

The codec is an `Either` on the presence of `npc`, with clean `DataResult` errors.

### 2.5 Flag values: numbers and `completed`

- Quest nodes write numbers as plain integers (`"1"`, `"2"`), and Quest end writes `"completed"`.
- **`FlagCondition` change:** in the numeric comparisons (`greater`, `greater_eq`, `less`, `less_eq`), the value
  `completed` counts as larger than every number. `carrots >= 3` stays true after the quest is done, and
  `carrots < 4` stays false. `equals` and `not_equals` still compare strings exactly.
- **`FlagOpAction` change:** `add` and `subtract` leave a `completed` flag unchanged (`add` used to turn any
  non-number into `0 + delta`).
- Both rules are documented in FORMAT.md and apply to every flag, not only quest flags. A flag that legitimately
  holds the word `completed` for another purpose gets the same ordering, which is harmless.

### 2.6 New condition — `npcs_ld:near`

| key | type | required | default |
|---|---|---|---|
| `x`, `y`, `z` | double | yes | — |
| `radius` | double 0.5..1024 | no | `4` |
| `dimension` | dimension id | no | any |

True when the player's position is within `radius` (spherical) and, if given, in that dimension. It is plain
and cheap, works in dialogs, `wait_for`, gates and visibility rules, and is not session-bound.

### 2.7 Quest index — `quest/QuestIndex` (server)

The index is built after every dialog load or reload: `DialogManager` reload, `/npcs_ld dialogs reload`, and an
editor save's `reloadLocal`. It scans every loaded graph recursively, including group sub-graphs.

```
QuestIndex
  quests: Map<String questId, QuestInfo>
QuestInfo
  start: NodeRef (graph id, group path, node id) + the Quest start node
  steps: Map<Integer value, List<NodeRef>>     checkpoints, with Quest start as value 1
  ends:  List<NodeRef>
  rewards: List<ItemStack>                      from the first Quest end's preview
  flagRefs: List<FlagRef>                       every flag condition or action on this key, anywhere (for the editor overview, §8.4)
```

- **Step lookup for value N:** the objective, location, description and target come from the first node with a
  non-empty value for each field (Quest start for 1, then the checkpoints for N, in graph id order).
- **The background check for N** uses the one node for N that has `conditions`. The validator rejects more than
  one (§3).
- The index lives next to `DialogManager` and never touches client classes. A change to it bumps
  `QuestIndex.generation`, which triggers a journal refresh (§6) and a visibility refresh (§5.3).

---

## 3. Validation

The per-graph rules go in `GraphValidator`. The cross-graph rules run once the index is built: they are logged
on reload, shown in the editor's Problems list, and added to the save reply as warnings.

**ERRORs (block editor saves):**
- `quest` missing or outside `[a-z0-9_.-]`, or `title` missing on a Quest start.
- A checkpoint `value` outside 1..9999.
- `advanced` wired while `conditions` is empty ("nothing will ever advance this step").
- A session-bound condition in a quest node's `conditions`: `talked_again`, `talking`, `key`, `screen_open`, or
  `npc_distance` (it measures to the conversation's NPC). There is no conversation in the background; use `near`
  or flag checks instead.
- A target with `npc` that is not a UUID, or a `near`/target `radius` out of range.

**WARNINGs (per graph):**
- An objective using headings or sizes (one-line surface).
- A Quest end whose `exit` leads back to itself or to a Quest start of the same quest.
- `only_forward: false` on a checkpoint reachable from an `advanced` wire (the background could move a player
  backwards).

**Cross-graph (warnings, shown in Problems, never block saves):**
- Two Quest start nodes for the same quest (the first by graph id wins; it is named in the message). This is an
  ERROR when both are in the same graph.
- Two nodes for the same quest and value with `conditions` (the first by graph id is used).
- Two nodes for the same value with different non-empty `objective` texts.
- A checkpoint or Quest end for a quest with no Quest start ("the journal won't list it").
- A `npc` target UUID that is not in the placement index (§5.6), for example a typo or a removed NPC.

---

## 4. Background progress

### 4.1 `quest/runtime/QuestTracker`

Runs on `END_SERVER_TICK` (Fabric) and `ServerTickEvent.Post` (NeoForge), after `DialogSessions.tick`.

- **Each player gets one pass every 20 ticks**, staggered by UUID hash, so a busy server spreads the work.
- **A pass:** for each quest in the index whose flag this player has as a number N, when the node for N has
  `conditions`, evaluate them (§4.3). When they pass, run the advance (§4.4).
- **Momentary conditions** (`menu_open`, `using_item`, `equipment`) can be true for less than a second, so a
  player whose current steps use one is also checked every 5 ticks for those steps only.
- **Players are looked up by UUID each pass** (`server.getPlayerList().getPlayer(uuid)`), never held.
- **Cost:** flag reads are map lookups, and most conditions are cheap. Counting conditions over large tags are
  the expensive case; results are memoized per pass. `/npcs_ld quests stats` prints microseconds per tick.

### 4.2 `quests.dat` — bookkeeping only

`quest/runtime/QuestProgressData extends SavedData`, at `<world>/data/npcs_ld/quests.dat`, keyed by player UUID.
**Flags stay the source of truth.** This file only holds what flags can't:

```
players:
  <uuid>:
    tracked: "carrots"                  # optional
    quests:
      carrots:
        value: "3"                      # the flag value the counters below belong to
        since: 1789650000000            # when that value was first seen (sorting, "new")
        seen: "2"                       # the value the player last viewed in the journal ("new" badge when different)
        baselines: [ 412 ]              # per condition index: counter total when the value was first seen
        banked: [ 0 ]                   # per condition index: progress kept for in-memory counters
```

- **Value changes from any source** (a checkpoint, a plain `flag` action, `/npcs_ld flags`) are noticed on the
  next pass or through the flag listener: `value` differs from the flag, so the entry re-arms. `since = now`,
  baselines are taken from the counters now, and banked resets to 0. A cleared flag removes the entry.
- **Saved** with world saves, and at the end of the tick in which a player disconnects.

### 4.3 Counting conditions

Counting conditions (`block_broken`, `entity_killed`, `item_used`, `damage_dealt`, and compat counters like
`spell_engine:cast_spell`, `waystones:teleported`, `economy_ld:bought`) count from when the step started, like
in `wait_for`.

- **Persistent counters** (vanilla statistics: blocks broken, entities killed, items used) keep counting while
  the player is offline. The stored `baseline` stays valid across restarts; progress = `count − baseline`.
- **In-memory counters** (`DamageTally` and the compat tallies, cleared when the server stops) are banked. On
  disconnect and at `SERVER_STOPPING`, before the tallies clear, the tracker does a final pass that stores
  `banked = count − baseline`. On join, or on the first pass after a restart, it rebuilds
  `baseline = count − banked`.
- **`CountingCondition` gains `default boolean persistent() { return false; }`,** and the three vanilla-stat
  conditions return true.
- **Progress display:** the first counting condition in `conditions` that is still short of its amount, as
  `current / amount`, clamped (the `wait_for` rule).

### 4.4 Following the `advanced` wire — `quest/runtime/QuestWalker`

When a step's conditions pass, the tracker walks from that node's `advanced` port with a new
`QuestContext(uuid, npc = null)`. It implements `DialogContext` and runs actions for real:
- `runCommand` uses the player as the source position, with the same permission handling as
  `ServerDialogContext`;
- `openDialog` opens a conversation (§4.5);
- `closeDialog` does nothing.

The walker follows the same rules as a conversation walk (`MAX_STEPS` 256, group input and output pins, random
and split handling) for nodes that need no player input:

| Node | Background behavior |
|---|---|
| `action`, `condition`, `gate`, `random`, `split`, `merge`, `note` | as in a conversation |
| `quest_start`, `checkpoint`, `quest_end` | as when walked (§2); their own `advanced` is armed through the new flag value |
| `bubble` | sent above the resolved NPC (§4.5), otherwise skipped |
| `dialog` (any presentation), `wait`, `wait_for` | **handover:** open a conversation at this node (§4.5) and stop the walk |
| `option` | reached only through a line; if wired directly, the walk stops with a log warning |

Before walking, the tracker re-reads the flag. If it is no longer N (a dialog moved it meanwhile), the advance
is dropped, so it never runs twice.

### 4.5 Opening a conversation from the background

`DialogSessions.openAt(ServerPlayer p, @Nullable Entity npc, ResourceLocation graphId, List<String> groupPath,
String nodeId, boolean fromBackground)` builds the frame stack the way `restoreParked` does, then walks from that
node.

**Which NPC:** the nearest loaded `NpcEntity` within 48 blocks of the player whose `NpcData.dialog` equals the
graph id and which the player can see (§5). If there is none, the conversation has no NPC and is anchored at the
player, as `/npcs_ld talk` is.

**Timing:** the handover is queued to the next tick, so a flag change earlier in the same chain has already
refreshed visibility. An NPC made visible by that change is paired on the client before the conversation
starts.

**When the player is already in a conversation:**
- **Waiting** (`wait_for`, pinned): park it, as `DialogSessions.open` does today, and open the new one.
- **Showing a line:** queue the handover until that conversation ends or starts waiting. Nobody's conversation
  is cut off mid-sentence. The queue holds one handover per quest.

**Blocking lines from the background:** `DialogPayloads.Update` gains `deferWhileScreenOpen` (true only for
conversations opened by `openAt(..., fromBackground = true)`, and only on their first line).
- The client holds such an update until `mc.screen == null`, then shows it.
- Pinned and `in_world` lines show at once.
- The server needs no change: a line waits for the player anyway.

### 4.6 Join, disconnect and stop

- **Join:** the first pass runs 20 ticks after joining. Banked counters rebuild their baselines, and the journal
  snapshot is sent (§7).
- **Disconnect:** a final pass banks counters, and `quests.dat` is marked dirty and saved that tick. Queued
  handovers are dropped; the step's conditions still hold, so the next pass after rejoining re-runs the advance.
- **Stop:** the final pass runs in `SERVER_STOPPING`, before `DialogSessions.closeAll()` and `DamageTally.clear()`.

---

## 5. NPC visible when

### 5.1 The field

`NpcData` gains `visibleWhen: Optional<Condition>`, JSON key `visible_when`, as the 14th codec field.

- **Decoded leniently:** a condition that fails to parse logs a warning and becomes `Optional.empty()`, so one
  broken rule can never reset the NPC through `NpcEntity.decode`'s fallback.
- **Edited** in the NPC panel (shift-click with the wand) with the existing `ConditionEditor`, and settable by
  command: `/npcs_ld npc set <npc> visible_when <json>` and `... visible_when clear`.
- **FORMAT.md:** the preset and `NpcData` section lists `visible_when`, covered by a `FormatDocTest` extension.

### 5.2 Per-player tracking

```java
// NpcEntity
@Override public boolean broadcastToPlayer(ServerPlayer player) {
    return super.broadcastToPlayer(player) && NpcVisibility.canSee(player, this);
}
```

`npc/NpcVisibility.canSee(ServerPlayer p, NpcEntity npc)`, in order:

1. **No `visible_when`:** true. One field read, so almost every NPC takes this path.
2. **Reveal mode** (§5.5): true.
3. **Sticky while talking:** true if `npc` is the NPC of `p`'s live conversation, so a flag change mid-talk
   never makes the NPC vanish under the player (that would close the conversation client-side). This is
   released when the conversation ends.
4. **A fresh cached verdict** for `(p instance, player epoch, npc generation)` is returned. A respawn creates a
   new `ServerPlayer`, which is a cache miss by itself.
5. **Otherwise** evaluate with `new AmbientContext(p, npc)` and cache the result. An exception logs once and
   counts as **visible**, so a quest can never be locked behind an NPC nobody can find.

Steps 1–4 allocate nothing, because vanilla asks this on almost every movement packet.

### 5.3 Refresh

`NpcVisibility.refresh(p)` bumps `p`'s epoch and marks `p` dirty. At the end of the tick, each dirty player gets
`p.serverLevel().getChunkSource().move(p)`, which re-asks `broadcastToPlayer` for every tracked entity and sends
spawn or remove packets where the answer changed.

| Trigger | Refresh |
|---|---|
| A flag of `p` set or cleared (new `PlayerFlagsData` listener, also fired by `/npcs_ld flags`) | `p` |
| `p`'s conversation ended (releases the sticky rule) | `p` |
| An NPC's `visible_when` edited | players within 160 blocks of that NPC |
| Dialog reload / quest index change | all online players, spread over 20 ticks |
| An op picks up or puts away the wand, or opens or closes the editor | that op |
| **Volatile rules** (anything besides `flag`, `permission` and `all`/`any`/`not` of them: time, weather, items, biome, `near`, …) | a round-robin sweep: each such NPC every 40 ticks, for players within 160 blocks; refresh only if the answer changed |

### 5.4 Guards: a hidden NPC still exists on the server

- **`mobInteract`:** returns `PASS` right away when `!canSee(player, this)`, so a modified client guessing the
  entity id gets nothing.
- **Damage:** invulnerable to players who can't see it.
- **Projectiles and building:** an NPC with `visible_when` sets `blocksBuilding = false` and
  `canBeHitByProjectile() = false`, so nobody fails to place a block on an empty-looking spot.
- **Pushing:** already off.
- **Ambient loop and bubbles:** `refreshAudience` and `broadcastBubble` skip players who can't see the NPC, so
  there are no bubbles from invisible NPCs.
- **Look-at:** the look goal skips players who can't see the NPC.
- **Sounds:** `play_sound` with `hearers: everyone` at a hidden NPC still reaches nearby players. The docs
  recommend `hearers: player`.

### 5.5 How ops see hidden NPCs

**Reveal mode** is on while an op (level 2) holds the NPC wand in either hand or has the editor open. It shows
every NPC regardless of `visible_when`, and the NPC renderer draws a dim "hidden for you" tag above NPCs whose
rule is false for that op. Reveal on and off each trigger a refresh for that op (§5.3).

### 5.6 Placement index: last known positions

`npc/PlacementIndex extends SavedData` (`<world>/data/npcs_ld/placements.dat`) keeps, per NPC UUID:
- name,
- dialog id,
- dimension,
- position,
- whether it has a `visible_when`,
- last seen time.

**Updates:** written on the first tick after load, every 100 ticks if the NPC moved more than a block, on
`setData`, and removed when the NPC is destroyed (not when it unloads).

**Used by:**
- `npc` targets for NPCs in unloaded chunks;
- the editor's NPC picker for targets (§8.2);
- the validator's unknown-UUID warning;
- `/npcs_ld npc find <name>`, which lists placements with click-to-teleport coordinates.

---

## 6. Journal

### 6.1 What it lists

For each quest in the index, the player's flag decides:

| Flag | Journal |
|---|---|
| unset | not listed |
| a number N | **In Progress**. The step is N; the objective, location, target and description come from §2.7, and progress from §4.3 |
| `completed` | **Completed** |
| anything else (an old string value) | **In Progress** with no objective, and a validator hint in the editor overview |

**Categories** come from the Quest start's `category`:
- Ids are `[a-z0-9_]`. The title is the lang key `npcs_ld.quest_category.<id>`, falling back to the capitalized
  id.
- Built-in order: `story`, `world`, `side`, `event`, then others alphabetically. Icons are optional lang-free
  item ids in the style JSON (§6.6).
- There are no category files.

**Chains:** quests whose Quest start has the same non-empty `chain` text are grouped under one header card (the
Genshin "The Outlander Who Caught the Wind" card), ordered by first start (`since` of their first value).

### 6.2 Layout

`client/quest/QuestJournalScreen extends CanvasScreen`, parchment nine-slices, sized in whole physical pixels per
journal unit (`p = max(2, round(windowHeightPx / 540))`, so dark ink stays crisp at every GUI scale). The window is
at most 600×340 units.

```
┌─────────────────────────────────────────────────────────────────────────────────────────┐
│ ❖ Journal         [ In Progress ]   Completed                                       [✕] │
├────┬──────────────────────────────┬─────────────────────────────────────────────────────┤
│ ▤  │ WORLD QUESTS                 │  Carrots for Bram                                   │
│All │ ┌──────────────────────────┐ │  ⌖ Bram's farm                                      │
│    │ │Village Tales             │ │ ┌─────────────────────────────────────────────────┐ │
│ ✦• │ └──────────────────────────┘ │ │ ›  Collect 8 carrots                     3 / 8  │ │
│    │  ◆ Carrots for Bram     42m  │ │    ▓▓▓▓▓▓▓▓▓▓▓▓▓▓▓░░░░░░░░░░░░░░░░░░░░░░░       │ │
│ ⚑  │ !⌖ Lost Sheep          210m  │ └─────────────────────────────────────────────────┘ │
│    │ STORY QUESTS                 │  Bram needs help with his harvest before the rain.  │
│ ☘  │  ⌖ The Guide            12m  │                                                     │
│    │                              │  Rewards:                                           │
│    │                              │  ┌────┐ ┌────┐                                      │
│    │                              │  │ ▣  │ │ ▣  │                                      │
│    │                              │  │ 3  │ │ 1  │                                      │
│    │                              │  └────┘ └────┘                                      │
│    │                              │                             [⌖ Cancel Tracking]     │
└────┴──────────────────────────────┴─────────────────────────────────────────────────────┘
```

- **Rail:** "All", then one entry per category with quests in the current tab. A red dot marks new things inside.
- **List:** `ScrollPanel` over `Stack.vertical()` with section rows (category), chain header cards, and quest
  rows. A quest row has the tracked diamond or a pin, a "!" when new, the title (`Label.tooltipWhenCut`), and
  the distance as secondary text ("—" without a target, the dimension's name elsewhere). Distances refresh every
  10 frames, computed on the client.
- **Detail:** title, location, the objective bar (with `current / amount` and a 3 px bar when there is
  progress), the description (Markdown, `{t:}`, inline `{item:}`), reward cards from §2.3 with tooltips, and
  **Track / Cancel Tracking** in a row that never scrolls.
- **Completed tab:** quests with a ✓, newest first, detail with rewards marked received.
- **Empty states:** "No quests in progress." / "Nothing completed yet." (lang keys in `en_us` and `uk_ua`).

### 6.3 New badges

A quest is **new** when its current flag value differs from `seen` (§4.2), so each new step lights it again.
Viewing it in the detail pane for 500 ms sends `MarkSeen(quest, value)`, and the badge clears at once on the
client.

### 6.4 Tracking

- One tracked quest per player, stored in `quests.dat`, set with `TrackQuest(quest | none)`.
- **Auto-track:** starting a quest while nothing is tracked tracks it (OQ5).
- **Completion:** completing or clearing the tracked quest untracks it.

### 6.5 Keybind and alias

- `key.npcs_ld.journal`, default **J** (OQ4), in the "NPCs LD" controls category; the same key closes the
  journal.
- The screen alias `npcs_ld:journal` lets tutorials `wait_for screen_open {screen: "npcs_ld:journal"}`.

### 6.6 Style JSON

A `journal` section in `npc_styles` (default `npcs_ld:parchment`) holds:
- nine-slices: window, card, row selected, objective bar;
- ink colors;
- the category icon item ids;
- the tracker anchor and offset.

Resource packs restyle the journal like dialogs, and FORMAT.md documents the keys.

### 6.7 Journal and dialogs

- **A blocking line** from any conversation replaces the journal. The journal remembers its tab, selection and
  scroll and reopens the same way.
- **Background blocking lines** wait while the journal is open (§4.5).
- **Pinned lines** draw over the journal as they do over other non-pause screens.
- **Opening the journal while a blocking dialog is up** isn't possible (the key does nothing then). A
  `close_screen` action closes the journal like any screen.

---

## 7. HUD tracker and marker

**Tracker:** `client/quest/QuestTrackerHud`, a `CanvasOverlay` at `center_left` (OQ6), clear of the pinned
dialog (`center_right`), the Arenas_LD timer (top), Economy_LD toasts (bottom-right) and minimap corners. It is
sized in journal units, under screens, and hidden with F1 and while a blocking dialog is open.

```
 ◆ Carrots for Bram              ← quest title, small, dim
   Collect 8 carrots             ← current objective, up to 2 lines
   Carrots             3 / 8 ▓▓░ ← progress, when there is some
   ⌖ 42 m ➚                      ← distance and turn arrow; "⇄ The Nether" in another dimension; "here" inside radius
```

- A "New objective" strip slides in for 2.5 s when the tracked quest's value changes.
- **Marker:** `Placement.WorldAnchored` over the target (the NPC's eye position when loaded, otherwise the
  position + 1.5), edge-clamped, with the distance under a diamond. It is hidden across dimensions and inside the
  radius.
- **Hide key:** `key.npcs_ld.toggle_tracker`, unbound, cycles tracker+marker → tracker only → hidden (saved in
  `config/npcs_ld/journal.json`).
- **Target resolution happens on the server** (the live NPC when loaded, otherwise the placement index) and is
  sent on step change, on a move of more than 1 block, and every 5 s while tracked. The client computes the
  distance each frame.

---

## 8. Editor

### 8.1 Palette

`NodeFactory.Entry` gains a `group` (`Dialog`, `Flow`, `Quest`, `Other`). The add-node menu and palette show
group headers, with **Quest** holding:

| Entry | Color | Default instance |
|---|---|---|
| Quest start | gold | `quest` = the dialog folder's first path segment (`world:carrots/...` → `carrots`), title "New quest" |
| Checkpoint | amber | the quest of the nearest Quest start or checkpoint in this graph; `value` = the highest used value + 1 |
| Quest end | green | the same quest |

`NodeFactory.registerNode` keeps working for addons (group `Other` unless given).

### 8.2 Inspector

- **Quest field:** a picker over the index's quest ids (with title), plus typing a new id.
- **Value (checkpoint):** an int field. The index's objective for that value shows under it ("2 · Go to the
  field…"), and the next free value is offered.
- **Objective, location, description, title, chain:** the existing `TextEditor` with Markdown, `{t:}` and the
  lang key picker. Extract-to-lang uses `quest.<quest>.<value>` for objectives and `quest.<quest>.title` and
  `.description` on Quest start.
- **Category:** a dropdown of the built-in ids plus the ones in use, or type a new one.
- **Target:** three buttons.
  - **My position** takes the editing op's block position and dimension.
  - **This NPC** takes the NPC whose editor this is.
  - **Pick NPC…** opens a list from the placement index: name, dialog, distance.
  - The radius is a number field.
- **Advance when:** the same condition list, `mode` and progress fields as Wait For. **Arrive at target** fills a
  `near` condition from the target. Session-bound conditions are hidden in the picker here.
- **Test** (op only):
  - **Set my flag to this step** sets `quest` to this value for yourself;
  - **Clear this quest for me** clears the flag and the `quests.dat` entry.

### 8.3 Node look

Quest nodes show one summary line: `carrots · 2 · Go to the field behind…`, `carrots · start · Carrots for Bram`,
`carrots · end · 1 reward`. The `advanced` port is drawn dashed, to read as "later". Checkpoints with
`conditions` show a small ⟳.

### 8.4 Quest overview — against split-dialog confusion

**Quests ▾** in the editor toolbar lists quest ids from the index. Choosing one opens a panel built on the
server:

```
carrots · Carrots for Bram · world                                             [✕]
 1  ◆ Quest start          world:carrots/bram_home · start             [Open ▸]
    flag check  is_set     world:carrots/bram_home · entry routing     [Open ▸]
 2  ◆ Checkpoint ⟳ near    world:carrots/bram_home · cp_field           [Open ▸]
 3  ◆ Checkpoint ⟳ item×8  world:carrots/bram_home · cp_collect         [Open ▸]
 4  ◆ Checkpoint           world:carrots/bram_home · cp_return          [Open ▸]
    visible when  = 4      NPC Bram (field) · 120 64 −300                [TP ▸]
    visible when  ≠ 4      NPC Bram (village) · 80 64 −310               [TP ▸]
    flag check  = 4        world:carrots/bram_field · entry             [Open ▸]
 ✓  ◆ Quest end · 1 reward world:carrots/bram_field · end               [Open ▸]
    flag check  = completed world:carrots/bram_home · entry routing     [Open ▸]
 ⚠ two objectives differ for value 4 (cp_return, bram_field:cp_4)
```

- **Rows** come from `QuestInfo` plus every flag condition or action on the key (the index's `flagRefs`) and
  every placement whose `visible_when` mentions it, grouped by the value they set or check.
- **Open ▸** opens that dialog at the node (a new `focus` path in `EditorPayloads.Open`). **TP ▸** runs the
  teleport command for the op.
- **Flag pickers elsewhere:** the `flag` condition and action forms show a value hint when the key is a quest id
  ("3 · Collect 8 carrots").

**Payloads (op level 2 on every handler):** `RequestQuestIndex` / `QuestIndexList` (ids, titles, values with
objectives) for pickers, and `RequestQuestOverview(quest)` / `QuestOverview(rows)`.

---

## 9. Networking

| Payload | Dir | Content |
|---|---|---|
| `QuestJournal` | S2C | full list for the player: quest id, title, category, chain, description, value, objective, location, progress, target view, rewards (item stacks), completed, new, since; server-baked per player locale through `Placeholders.apply`; sent on join and on `RequestJournal`, chunked with first/last flags past 256 quests |
| `QuestJournalDelta` | S2C | one quest added, changed or removed |
| `QuestProgress` | S2C | quest id, current, amount; only when changed, at most once per pass |
| `QuestTracker` | S2C | tracked quest id or none, and the target view (entity id + UUID when loaded, position, dimension, radius, approximate) |
| `TrackQuest` | C2S | quest id or none; the server checks the player has that quest in progress |
| `MarkSeen` | C2S | quest id and value; ignored unless it matches the player's current flag value |
| `RequestJournal` | C2S | sent when the journal opens with a stale revision |
| `RequestQuestIndex`, `QuestIndexList`, `RequestQuestOverview`, `QuestOverview` | C2S/S2C | editor, op level 2 |

- **Trust:** the three player C2S payloads carry no authority. The server re-reads flags and ignores anything
  that doesn't match.
- **Registration:** every payload is registered in the four sites and has a codec test.

---

## 10. VectorLib

Everything ships with NPCs_LD fallbacks. These are proposals for the owner to approve later:

| # | Proposal | Fallback |
|---|---|---|
| VL-1 | `Icons`: `pin`, `diamond`, `exclamation`, `target` | `client/quest/JournalIcons` (`Path2D`) |
| VL-2 | Variable-height `VirtualList` | `ScrollPanel` over `Stack.vertical()` |
| VL-3 | `Badge` widget | `Shapes.circle` + `TextNode` |
| VL-4 | Off-screen state for world-anchored overlays (clamped, edge angle) | `ScreenProjection.project` each frame |

`vectorlib_min_version` goes from 0.2.4 to **0.2.5** in Stage 4. The journal uses `tooltipWhenCut`, and NeoForge
`jarJar` follows this property.

---

## 11. Stages

**Every stage ends with:**
- `./gradlew build` passing;
- both loaders launching;
- CHANGELOG entries;
- FORMAT.md and `FormatDocTest` in sync;
- README prose where behavior is visible;
- codec tests for every new codec (in `common/src/test/java/net/ledok/npcsld/dialog/`).

### Stage 1: visible when

- `NpcData.visible_when` with lenient decode.
- `NpcVisibility` (`canSee`, cache, sticky rule, refresh, volatile sweep).
- A flag change listener on `PlayerFlagsData`.
- The guards (§5.4), reveal mode (§5.5), the NPC panel field, and the command.
- **Tests:** `NpcDataVisibleWhenCodecTest` (round trip, lenient bad condition), `VisibilityRulesTest`
  (volatile vs flag-only classification).
- **Acceptance:** two NPCs on `carrots = 4` / `≠ 4`. `/npcs_ld flags set <you> carrots 4` swaps which one you see
  within a tick; a second player keeps their own view; the wand reveals both with the tag; building on a hidden
  NPC's spot works.

*Useful on its own:* existing flag quests can move NPCs as soon as this ships.

### Stage 2: quest nodes, index, validator, editor

- The three node types, the step fields, targets, and `npcs_ld:near`.
- The `completed` flag rules (§2.5).
- `QuestIndex`, the validator rules (§3), the palette group, inspector forms and node look, and the Quest
  overview (§8.4).
- FORMAT.md entries under the existing node and condition headings.
- **Tests:** `QuestNodesCodecTest`, `NearConditionCodecTest`, `FlagCompletedOrderingTest`, `QuestIndexTest`
  (step lookup, duplicates, rewards preview), `QuestNodeValidatorTest`.
- **Acceptance:** build the §1 walkthrough in game with dialogs only. Walking the conversation sets the flags,
  `only_forward` stops a replay from lowering them, and the overview lists every node, check and placement with
  working Open ▸.

### Stage 3: background progress

- `QuestTracker`, `QuestProgressData` (`quests.dat`), baselines and banking, `CountingCondition.persistent`.
- `QuestWalker` with `QuestContext`.
- `DialogSessions.openAt` and handover queueing.
- The client `deferWhileScreenOpen` rule.
- **Tests:** `QuestProgressStoreTest` (save/load, re-arm on value change), `QuestWalkerTest` (handover points,
  flag re-read guard), `BankingTest`.
- **Acceptance:** the carrot quest advances through 2 → 3 → 4 with no conversation open; a relog in step 3 keeps
  the carrot count; a background chain ending in a blocking line waits while the inventory is open and shows
  when it closes; a background line while another NPC is mid-sentence waits for that conversation to end.

### Stage 4: journal

- The payloads (§9), `ClientQuests`, `QuestJournalScreen`, the J key, the alias, new badges, tracking,
  auto-track, the style JSON section, and the VectorLib min version bump.
- **Tests:** `JournalPayloadCodecTest`, `JournalViewBuilderTest` (categories, chains, completed, new).
- **Acceptance:** the §6.2 wireframe at 1920×1080 GUI scale 2, 3 and 4; badges clear on view and light again on
  the next step; rewards show from Quest end.

### Stage 5: HUD tracker and marker

- `PlacementIndex`, server-side target resolution, `QuestTracker` payload, `QuestTrackerHud`, the marker, the
  "new objective" strip, and the hide key.
- **Test:** `TargetResolverTest`.
- **Acceptance:** the tracker follows the carrot steps; the marker points at the field, then at field Bram (also
  when his chunk is unloaded: approximate); another dimension shows "⇄".

### Stage 6: migration and docs

- Convert the bundled `example_farmer` and `tutorial_pickaxe` to quest nodes.
- README sections on quests and visibility, and API.md for the new `CountingCondition.persistent` and any addon
  hooks.
- A short FORMAT.md recipe for the owner's own tutorial: `set_stage` action nodes become Checkpoints with
  objective text, and existing `wait_for` nodes can stay or move into checkpoint conditions.

---

## 12. Open questions (with the default this plan uses)

| # | Question | Default |
|---|---|---|
| OQ1 | `completed` sorts above every number in flag comparisons, and `add` leaves it alone (§2.5) | **Yes** |
| OQ2 | Checkpoints never lower progress unless `only_forward: false` | **Yes** |
| OQ3 | A background conversation waits while another conversation shows a line, and parks one that is waiting | **Yes** |
| OQ4 | Journal key | **J**; JourneyMap also defaults to J, and the pack preset decides |
| OQ5 | Auto-track a newly started quest when nothing is tracked | **Yes** |
| OQ6 | Tracker position | **center_left** |
| OQ7 | Progress per player, not shared with a party | **Per player** |
| OQ8 | Currency and effects in the reward preview | **give_item only for now**; `economy_ld:balance` and effect actions later |

## 13. Dropped from the previous plan

- Quest-line files and a separate quest model.
- Quest-owned talks and topic menus.
- Phase container levels in the editor.
- Character ids.
- Phase aliases.
- `quests.dat` as the source of truth (it is bookkeeping now).
- Declared reward types with their own delivery chain and Economy bridge (rewards are dialog actions).
- Repeat cooldowns (use `restart: true` plus your own checks).
