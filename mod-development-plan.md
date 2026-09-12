# Development Plan: VectorLib + NPC Dialog Mod

Target: **Fabric 1.21.1** first, **NeoForge** port afterward. Two mods, one shared architecture philosophy: keep everything possible in loader-agnostic common code.

---

## Shared Foundations (both mods)

**Project structure.** MultiLoader Template layout per mod: `common/` (vanilla-only code, ~95% of everything), `fabric/` (thin glue: entrypoints, event registration, networking registration), `neoforge/` (empty until the port). Loader-specific behavior hidden behind interfaces in `common`, implemented per loader via `ServiceLoader`.

**Mappings.** Mojmap (official mappings) — required for painless multi-loader common code.

**Serialization.** Mojang Codecs everywhere: dialog graphs, NPC data, style definitions, presets. All files are plain JSON.

- Editor round-trips would destroy JSON5 comments anyway, so JSON5 gains nothing in a hybrid workflow.
- Plain JSON gets full external tooling (editors, validation, git diffs) and community shareability.
- Codecs serialize to JSON natively and survive version bumps well.

**Networking.** Vanilla `CustomPacketPayload` + `StreamCodec` (1.21.1 style) — both loaders wrap the same system, so payload definitions live entirely in `common`.

**Dependency direction.** NPC mod depends on VectorLib. The dialog editor and all dialog rendering go through VectorLib's canvas, so the editor doubles as the library's stress test.

---

## Mod 1: VectorLib (rendering library)

### M1.1 — Core render plumbing
- Render event abstraction (interface in common; Fabric impl uses `WorldRenderEvents` + `HudRenderCallback`; NeoForge later uses `RenderLevelStageEvent`).
- Camera-relative transform helpers (world pos → pose stack, partial-tick interpolation).
- First primitives: 3D line strip, billboard text at a `Vec3` (nameplate-style: translate, apply camera rotation, scale ~0.025, `TextRenderer` with see-through + background options).
- **Done when:** a test command draws a line and floating text in-world on Fabric.

### M1.2 — Vector canvas
- Retained-mode scene graph: `VectorCanvas` with primitives — line, polyline, rect, arc, bezier, text — each with stroke/fill/transform.
- **Nine-slice panel drawing as a first-class primitive** (corners fixed, edges tiled/stretched, center filled). This is the backbone of the entire dialog theming system.
- Decoration slots: named texture attachments with anchor points (e.g. ornament at panel top-center).
- Tessellation into `VertexConsumer`s with custom `RenderLayer`s.
- **Done when:** the same canvas renders identically on the HUD and on an in-world quad.

### M1.3 — Presentation modes
- **Screen-anchored:** fixed HUD positions (center, bottom, corner toast, explicit x/y/size).
- **World-anchored:** project a 3D point (entity + offset) to screen space per frame, clamp to screen edges, draw the canvas there in 2D. (The Saint's Dragons style — NPC stays visible, box follows them.)
- **In-world:** true 3D billboard/fixed quad with depth control.
- Blocking vs non-blocking: real `Screen` (captures input) vs HUD overlay (player keeps moving; options via number keys/scroll).
- **Done when:** one demo canvas can be shown in all three modes via config toggle.

### M1.4 — Path preview & polish
- Polyline paths through waypoints: dashed style, gradient color, depth-test toggle (see through walls), animated flow via dash-offset scrolling.
- API cleanup, javadoc, publish to Modrinth + a Maven for the NPC mod to depend on.

---

## Mod 2: NPC Dialog Mod

### M2.1 — Dialog graph data model (pure data, no UI)
Node types (matching the node-editor design):
- **DialogNode** — text, speaker name, style override, presentation override.
- **OptionNode** — player choice text, optional condition to be visible/enabled.
- **ConditionNode** — gate on graph flow (see condition registry below).
- **ActionNode** — executed when flow passes through it.
- **GateNode** — or / and / xor combination of inputs.
- **GroupNode** — nested sub-graph with its own title and canvas (openable, like a factory-planner blueprint). Critical for keeping large quest NPCs readable.
- **Entry edges** — prioritized, conditional entry points: "if quest_done → dialog3, else if met_before → dialog2, else → dialog1." Fixes Easy NPC's biggest complaint (fixed entry point).

Edges: `(fromNode, fromPort) → (toNode, toPort)`. Whole graph has a Codec.

**Condition registry (v1 set):** player HP %, advancement obtained, dialog flag set (see below), item in inventory, permission level. Registry-based so more can be added without touching core.

**Action registry (v1 set):** run command (as NPC or as player), give item, set/clear dialog flag, close dialog, open another dialog.

**Dialog flags:** simple per-player key-value store persisted in player data — powers "one-time" dialogs and quest-ish state. State changes happen **only** in ActionNodes, never as a side effect of opening/closing a window (fixes Easy NPC's broken one-time-dialog semantics).

**Command action safety (lessons from Easy NPC's issue tracker):**
- Explicit permission level per command action, visible on the node.
- Editor-side validation: red warning badge on nodes whose command needs a permission the NPC can't grant.
- Server-side allowlist config, but errors surface in the editor/chat for the NPC owner — not just silent server-log warnings.

**Storage:**
- Dialog graphs: JSON in datapack location (`data/<ns>/npc_dialogs/*.json`) — vanilla `/reload` compatible. NPCs reference a dialog ID.
- In-game editor writes to the world's `data/npcs_ld/dialogs/` folder (`world:` ids) or the instance config (`config:` ids), so GUI-created and hand-written dialogs are the same files. Hybrid editing for free. *(As built — an early draft said "generated datapack".)*
- **Presets:** exported JSON bundles (appearance + dialog graph + style reference) in `config/<mod>/presets/`, importable in-game. Shareable as single files.

**Done when:** a hand-written JSON graph loads, validates, and round-trips through the Codec.

### M2.2 — NPC entity (full NPC)
- Base humanoid entity: no AI aggression, look-at-player, configurable name.
- **Skin system:** player-name skins, URL skins, bundled default skins. (Skin fetching/caching is fiddly — budget real time here.)
- Model variants: start with humanoid classic + slim; add villager-style and others later.
- Poses: standing, sitting, custom limb rotations (stored in NPC data).
- Spawn egg + `/npcs_ld npc …` commands (the root became `/npcs_ld`, not `/npc`); config wand or crouch-interact to open editor (Easy NPC's UX here is good — keep it).
- NPC data (appearance, pose, dialog reference, default style) in entity NBT; exportable as preset.
- **Done when:** spawnable NPC with custom skin and pose that opens a placeholder dialog on interact.

### M2.3 — Dialog runtime (server-authoritative)
- `DialogSession` per player-NPC interaction: walk graph from entry edges, evaluate conditions **server-side**, send current dialog text + visible options to client, receive choice, run actions, advance.
- Networking payloads: open/update/choose/close.
- Locked options: conditions can hide an option entirely or show it disabled (grayed) — per-option setting.
- **Done when:** a full conversation with conditions, branches, and a `/give` command action works from a hand-written JSON file, before any editor exists.

### M2.4 — Dialog presentation & theming
- Style definitions as **resource-pack JSON**: nine-slice panel texture, padding, name label style, body text (color, font, typewriter chars-per-tick, per-char sound), option button texture + layout (attached or floating stack), open/close animation, decoration slots.
- Placement as part of style/node: screen-anchored, world-anchored (follow NPC), in-world.
- Resolution order: NPC default style → dialog node override → inline field override.
- Ship two reference themes: medieval parchment + sci-fi holo. Themes are pure resource packs — community can publish theme packs with zero code.
- **Done when:** the same dialog graph renders in both themes, including a world-anchored non-blocking variant.

### M2.5 — In-game node editor
The big build. All rendering through VectorLib.
- Canvas `Screen`: pan/zoom (pose-stack transform + inverse mouse mapping), draggable nodes, bezier edges between ports.
- Node palette + creation, per-node inspector panel (text, conditions, actions, style dropdown with live preview using the real render path).
- Right-click context menu: Open / Title / Cut / Copy / Paste / Delete. Multi-select copy/paste.
- GroupNode drill-down with breadcrumb/back navigation.
- Validation badges (missing edges, permission warnings, unreachable nodes).
- Save & hot-reload button → writes JSON to the world's `data/npcs_ld/dialogs/` (or the config folder) → live in game immediately.
- Preset export/import buttons.
- **Done when:** a nontrivial quest dialog can be built start-to-finish without touching a text editor — and the JSON it writes is clean enough to hand-edit.

### M2.6 — Polish & release
- Editor UX pass (undo/redo, snapping, search).
- Docs + example preset pack.
- Modrinth/CurseForge release for Fabric 1.21.1.

---

## Phase 3: NeoForge Port
- Add `neoforge/` glue modules to both mods: entrypoints, render event impls, networking registration, entity registration.
- If the common/loader boundary was kept clean, this is days, not weeks.
- Set up CI to build both loaders from one repo per mod.

---

## Build Order (interleaved)

1. VectorLib M1.1–M1.2 (core + canvas)
2. NPC mod M2.1 (data model) — can run in parallel with lib work
3. NPC mod M2.3 (runtime, using hand-written JSON) — playable dialogs early
4. VectorLib M1.3 (presentation modes)
5. NPC mod M2.2 (entity + skins)
6. NPC mod M2.4 (theming)
7. VectorLib M1.4 (paths + publish)
8. NPC mod M2.5 (node editor — largest single chunk, ~half the total NPC-mod effort)
9. M2.6 release, then NeoForge port

Rationale: playable dialogs exist by step 3, so every later feature can be tested in real gameplay. The editor comes last because it depends on everything else being stable — graph model, runtime, styles, and the vector canvas it renders with.

---

## Open items (decide later, low risk)
- Mod names / mod IDs.
- Trading: v1 punt — a "run command" or "open vanilla merchant screen" action covers basic cases; real trading UI is a v2 feature.
- Scripting API for other mods: the condition/action registries already are the API surface; document them in v2.
- Extra model types (villager, custom geometry), Epic Fight-style animation integrations: post-v1.
