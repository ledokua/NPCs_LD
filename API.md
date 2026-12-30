# NPCs_LD addon API

Other mods can add **conditions**, **actions** and **node types** to the dialog system. The registries are
the API surface; the editor shows a raw-JSON editor for any type it doesn't know, so even a bare
registration is fully usable — a `Forms` entry upgrades it to proper fields.

## Setup

Depend on `npcs_ld` (and compile against its jar), then tell NPCs_LD about your two classes:

**Fabric** — `fabric.mod.json` entrypoints:

```json
"entrypoints": {
  "npcs_ld": ["com.example.myaddon.MyAddon"],
  "npcs_ld_client": ["com.example.myaddon.MyAddonClient"]
}
```

**NeoForge** — `ServiceLoader` provider files in your jar:

```
META-INF/services/net.ledok.npcsld.api.NpcsLdAddon         → com.example.myaddon.MyAddon
META-INF/services/net.ledok.npcsld.api.NpcsLdClientAddon   → com.example.myaddon.MyAddonClient
```

The `npcs_ld` entrypoint / `NpcsLdAddon` runs on both sides after NPCs_LD's registries exist;
`npcs_ld_client` / `NpcsLdClientAddon` runs on the client after the editor's form registry exists. A
multi-loader addon can ship both declarations in one class pair.

## A complete condition: "time of day"

**1. The condition** — a record with a `MapCodec` and a `test`:

```java
public record TimeCondition(int minTime, int maxTime) implements Condition {
    public static final MapCodec<TimeCondition> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Codec.intRange(0, 23999).optionalFieldOf("min", 0).forGetter(TimeCondition::minTime),
            Codec.intRange(0, 23999).optionalFieldOf("max", 12000).forGetter(TimeCondition::maxTime)
    ).apply(i, TimeCondition::new));

    public static ConditionType<TimeCondition> TYPE;

    @Override public ConditionType<?> type() { return TYPE; }

    @Override
    public boolean test(DialogContext ctx) {
        long t = ctx.player().level().getDayTime() % 24000;
        return t >= minTime && t <= maxTime;
    }
}
```

**2. Register it** (`npcs_ld` entrypoint):

```java
public class MyAddon implements NpcsLdAddon {
    @Override
    public void register() {
        TimeCondition.TYPE = ConditionTypes.register(
                ResourceLocation.fromNamespaceAndPath("myaddon", "time"),
                new ConditionType<>(TimeCondition.CODEC));
    }
}
```

Done — the condition now loads/saves in dialog JSON, evaluates in conversations, and appears in the
editor's condition dropdown (with a raw-JSON field editor).

**3. Optional editor form** (`npcs_ld_client` entrypoint) — friendly fields instead of raw JSON:

```java
public class MyAddonClient implements NpcsLdClientAddon {
    @Override
    public void registerClient() {
        Forms.condition(TimeCondition.TYPE, "time of day", () -> new TimeCondition(0, 12000), Forms.Form.of(
                new Forms.Field<>("from (0-23999)", Forms.Field.Kind.INT, List.of(),
                        c -> String.valueOf(c.minTime()), (c, v) -> new TimeCondition(parse(v, c.minTime()), c.maxTime())),
                new Forms.Field<>("to (0-23999)", Forms.Field.Kind.INT, List.of(),
                        c -> String.valueOf(c.maxTime()), (c, v) -> new TimeCondition(c.minTime(), parse(v, c.maxTime())))));
    }
}
```

Field kinds: `TEXT`, `INT`, `FLOAT`, `BOOL`, `ENUM` (pass options), `ITEM` (gets the item picker),
`RESOURCE`, `JSON` (gets the ✎ big editor), `COMPONENT` (the value is the text component as JSON, e.g.
`ComponentSerialization.CODEC` through `Forms.toJson`; it is edited as Markdown text with the rich text editor, or as
JSON when Markdown can't express the component).

`RESOURCE` and `ENUM` option lists may hold a single marker instead of literal options — the editor then
resolves it against live game data and offers a searchable picker: `@sounds`, `@advancements`, `@biomes`,
`@dimensions`, `@dialogs`, `@poses`.

## Actions

Identical shape: implement `Action` (a `MapCodec`, `type()`, `execute(DialogContext)`), register through
`ActionTypes.register`, optionally add a `Forms.action` entry. `DialogContext` gives you the player, the
NPC, per-player flags, and command execution with permission enforcement. `requiredPermissionLevel()`
(default 0) feeds the editor's permission warnings.

## Node types

`NodeTypes.register(id, new NodeType<>(codec, ports))` makes a node type load, save, validate and wire in
the editor. On the client, `NodeFactory.registerNode(entry, factory)` adds it to the add-node menus.
Runtime behavior is currently limited for third-party nodes: unknown types pass flow straight through
their `next` port — most custom logic fits better as a condition or action. If you need real node
semantics (multiple outputs, timing), open an issue; a runtime hook is planned.

## Quests in the journal

An addon that keeps quests of its own can show them in NPCs_LD's journal, in the quest list on the screen and as marks
over NPCs. The quests stay yours — progress, rewards and saving are your business; NPCs_LD only shows what you last said.
From the server thread, on join and after every change, hand over the whole list:

```java
private static final ResourceLocation SOURCE = ResourceLocation.parse("myaddon:quests");

JournalEntry.Place baker = new JournalEntry.Place(Optional.of(globalPos), Optional.of(npc.getUUID()));
QuestJournal.set(player, SOURCE, List.of(
        JournalEntry.of(ResourceLocation.parse("myaddon:bread"),
                        new JournalEntry.Category("bakery", Component.literal("Bakery"), new ItemStack(Items.BREAD)),
                        Component.literal("Bread for the Fair"), JournalEntry.Status.ACTIVE)
                .description(Component.translatable("myaddon.bread.story"))
                .giver(Component.literal("Bram"), baker)
                .objective(Component.literal("Bake bread"), 3, 8)
                .reward(new ItemStack(Items.EMERALD, 4))
                .note(Component.literal("Opens the bakery's cellar"))
                .branch(Component.literal("Bram"))
                .after(List.of(ResourceLocation.parse("myaddon:flour")))
                .build()));
```

Only the quests that differ from the last call are sent, so calling too often costs just the comparison. An empty list
takes your quests out of the journal, and sources never touch each other's. The entry's `Status` decides the rest: `READY`
and `ACTIVE` quests stand in the list on the screen, `AVAILABLE` and `LOCKED` ones only in the journal, `COMPLETED` ones in
its second tab. The marks go over the NPC of `giverAt`, and for a `READY` quest over the NPC of `target` when it has one. A
`Place` may hold a position, an NPC or both: the client follows the NPC while it is near, falls back to the position, and
shows no distance when it only knows the NPC. On the client, `QuestJournalScreen.open(questId)` opens the journal at a quest,
and `ClientJournal.has(source)` tells whether your quests are in it.

The journal gets a **map** once any quest says what it comes `after`. `branch` is the part of the map it
stands in, usually named for whoever gives it; a quest without one goes with those before it. `mapOnly()` puts
an entry on the map and nowhere else, for quests that are still ahead. Leave all three out and nothing
changes. `FAILED` entries stand in the second tab with their `description` as the reason. New statuses may
follow, so give a `switch` over `Status` a `default`.

## Quests made in dialogs

Quests that authors put together from quest nodes are open to other mods through
`net.ledok.npcsld.api.Quests`, on the server thread: whether one is available, active, completed (and with
which `outcome`) or failed, which `step` it is in, and `take` and
`fail`. A quest that doesn't exist is simply none of these.

Your mod's own doings become quest objectives without a condition of your own: agree on a name with the
author, who gives an objective the condition `npcs_ld:event` with it, and say when it happens:

```java
Quests.event(player, "bridge_repaired", 1);
```

A condition that counts for itself can implement `QuestCounter`. It then works as an objective and hears of
the player's kills, deaths and time, and of the events above, through its `killed`, `died`, `tick` and `event`
methods.

`Quests.reputation(player, id)` reads a player's reputation and `Quests.addReputation(player, id, amount)`
changes it the way a dialog does, friends and rivals included. `QuestEvents.LISTENERS` and
`ReputationEvents.CHANGED` tell of every change, whoever made it: a dialog, a command, the clock or another
mod. They come in the order things happen (`TAKEN` before the first `STEP`), and `FORGOTTEN` says that an operator
took a quest out of the player's past. A condition from your mod in an NPC's `visible_when` outlives your mod: while it is
missing the condition is kept unread, and works again when it is back.

## Stability

Pre-1.0: signatures may still shift between minor versions; the shapes above (codec + registry + form) are
the intended long-term surface.

## Hooks beyond types

- **`DialogEvents.STARTED` / `DialogEvents.ENDED`** — server-side listeners `(player, npc, dialogId)`; fired when a
  conversation begins and when it ends (however it ends). Add from your `npcs_ld` entrypoint.
- **`Forms.group(namespace, label)`** — name the picker group for every type registered under your namespace.
  Without it your types still appear, grouped under the raw namespace.
- **`SuggestionPicker.register("@marker", supplier[, labeler])`** — a live option list a `RESOURCE`, `ENUM` or
  `LIST` field can name in its options; resolved when the picker opens, on the client. The optional labeler
  turns an id into the display name pickers show beside it.
- **`Field.Kind.LIST`** — several ids from one `@marker`, held as a comma-separated string; the inspector shows a
  summary button that opens the multi-select picker.
