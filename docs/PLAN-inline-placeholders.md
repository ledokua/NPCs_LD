# Plan: inline item/image placeholders in dialog text

Approved 2026-09-15. Adds render-level placeholders alongside the text ones (`{player}`, `{t:}`, `{key:}`):
icons and images drawn inside dialog text. Syntax family (colon style, args after `|`):

- `{item:minecraft:diamond_sword}` — inline item icon, locked to line height (8 px), drawn like a shrunken
  hotbar slot; hovering it in the dialog screen shows the vanilla item tooltip.
- `{item:minecraft:carrot|x12}` — same with a stack-count badge.
- `{image:ns:textures/icons/skull.png}` — inline texture at line height, width follows the texture's aspect.
- `{image:ns:textures/art/table.png|64x64|center}` — explicit size makes it a **block**: its own line in the
  dialog body, aligned `left`/`center`(default)/`right`, or `fit` to stretch to the body's inner width
  (FTB Quests model: images with sizes are line widgets, never inline).

## Mechanism

Resolution is client-side at display time (like `{key:}`), in one combined pass with it. A placeholder is
replaced by a single invisible marker glyph from a `space`-provider font (`assets/npcs_ld/font/inline.json`,
private-use chars with exact pixel advances, no texture): the char reserves exactly the icon's width, cannot
be line-broken, and counts as one character for the typewriter (`ComponentSlicer`). The payload (item id,
count, texture path) rides in the marker's `Style` insertion string, which survives `font.split` wrapping.

VectorLib `TextNode` gets a single-consumer **inline renderer hook**: while drawing each line it walks the
style runs, and on a marker style calls the registered renderer with the glyph's position. NPCs_LD registers
the renderer (`ItemRenderer.renderStatic` with the canvas pose+buffers — works on HUD *and* in-world, so
bubbles get icons too). On HUD targets the renderer records screen rects for tooltip hit-testing.

Server side stays hands-off for dialog text but converts `{item:id}` in **chat** messages (`MessageAction`,
whose renderer we don't own) into a hoverable `[Item Name]` component.

Performance rules baked in: parse once per line change, never per frame; cache payload→ItemStack and
texture-size lookups (including misses); icon draw cost ≈ one hotbar slot.

## Stages

1. *(done 2026-09-15)* **Inline `{item:}` end-to-end** — font json; `InlineIcons` client pass + renderer + tooltip in
   `DialogScreen`; pass applied in `ClientDialogState.handleUpdate`, `NpcBubbles.show`, the history log's
   picked-option line (fixes the existing `{key:}` gaps there too), and the wait_for progress label; icons
   drawn in the history log's `font.split` path; chat fallback in `MessageAction`; `GraphValidator` WARNING
   for unknown item ids; VectorLib `TextNode` hook; tests + README/CHANGELOG both repos.
2. *(done 2026-09-15)* **`{PH}` toolbar button + resolved editor preview** — also: `{item:}` arguments
   parsed by shape in any order, with validator warnings for unknown arguments, malformed placeholders and
   message action texts; a `PlaceholderCatalog` (+ `PlaceholderDocsTest`) as the menu's single list — `TextEditor` toolbar button opening a placeholder
   picker (per-entry smarts: `{item:}` → `ItemPickScreen`, `{key:}` → key-mapping list, `{t:}` → lang keys,
   plain ones insert directly with a description); the preview pane runs the client passes so items,
   `{player}`, `{key:}` render resolved.
3. *(done 2026-09-15)* **Virtualized pickers + two-column `{t:}`** — as built: VectorLib `VirtualList`,
   `Button`/`Label`/`Toggle.secondary`, `ContextMenu` secondary text + fit width + theme + scrolling (a
   cross-mod survey showed secondary labels and the virtual list pay off in Arenas_LD too; a two-column
   context menu alone would not) — VectorLib `VirtualList` widget (only visible rows exist;
   scrollbar from total count) removing `SuggestionPicker.MAX_SHOWN` everywhere; lowercase-precomputed
   filtering; `{t:}` picker lists client `Language` keys + server npc_lang keys (small editor payload),
   key left / translation right (ellipsized), badge on server-shipped keys.
4. *(done 2026-09-15)* **Inline `{image:}`** — texture blit at line height, aspect from cached texture dimensions.
   As built: image glyphs `U+E100+n` advance n px (1–130) so each image reserves its own width; `InlineTextures`
   reads PNG size + `.png.mcmeta` animation once per texture per resource reload (animations play); `textures/`
   and `.png` optional in the id; validator warns about images in `message` texts; `{PH}` → `TexturePicker`
   (virtual list of every `textures/**.png`, hover preview that releases textures only it loaded). Also closed
   the stage-1 tag review: datapack dialogs re-validated on tags loaded (Fabric `TAGS_LOADED`, NeoForge
   `TagsUpdatedEvent`), tags dropped by `/reload` filtered by holder membership, tag icons read once a second.
5. *(done 2026-09-15)* **Block `{image:}`** — body layout splits text/`ImageNode`/text vertically in `DialogPresentation`;
   validator warns on block images in bubbles/options (renderer falls back to inline sizing there).
   As built, instead (user-approved): a VectorLib `TextNode` hook — `InlineRenderer.lineHeight` makes a marker's
   line taller and `draw(…, Line)` passes the line box — so one text node lays blocks out and no presentation
   code splits bodies. `InlineIcons.apply(text, blocks)` gives each sized `{item:}`/`{image:}` a line of its own
   (breaks added, adjacent spaces dropped); blocks draw left/center/right/fit within the wrap width, shrink when
   wider, block items show their count. A wrapping text holding a taller line measures as wide as its wrap
   width, so bounds, tooltips and bubble widths cover the block. Works in dialog bodies, bubbles, the text editor
   preview and the history log (now pixel-scrolled); options, speaker and progress labels stay inline
   (validator `Surface.LINE` warning; `PlaceholderCatalog.Scope.OPTION` previews options as one line).
6. *(done 2026-09-15)* **Later** — real styled dialog preview in the editor (feed the editor text into a real
   `DialogPresentation` with a style dropdown); `{player_head}` inline icon.
   `{player_head}` *(done 2026-09-15)* — as built: only the viewer's own head (no `{player_head:Name}`, no
   `{npc_head}`). `PlayerHeadPlaceholders` parses it with `PlaceholderArgs` (size/position; count and light are
   unknown) and gives the validator the `{image:}`-style warnings (chat, unknown args, `Surface.LINE` blocks,
   malformed). `InlineIcons` shares the one `INLINE` pass: inline it is the square image glyph (`U+E100+10`,
   insertion `npcs_ld:head`), sized or positioned in wrapped text a `block|head|…` (16×16 unsized). Drawn as two
   `ctx.textured` quads — face UV 8,8 and hat UV 40,8 of the 64×64 skin, hat one layer in front — with the skin
   read from `Minecraft.player.getSkin()` at draw time (default skin without a player), so a late-loading skin
   shows without re-applying text. Chat leaves it as written. `PlaceholderCatalog` TEXT entry, CLIENT scopes.
   Styled preview *(done 2026-09-15)* — as built, two parts. Context: `Inspector` passes a
   `StyledPreview.Home(kind, nodeId, model::graph)` for dialog, option and bubble texts through a new
   `TextEditor.open(…, home, …)` overload (old overloads delegate with null; NPC names and `message` texts keep
   the plain preview). The graph is read on each rebuild, so edits/undo under the popup are picked up and a
   vanished node previews as the text alone. `StyledPreview.build` mirrors the runtime: style = node override
   (an option: its offering line's) → NPC `data().style()` → default, then the node's presentation override,
   `Placeholders.preview` + `ClientKeyText.apply(view, itemLight)`; options walked like
   `DialogSession.collectOptions` (both condition/gate branches, all enabled, sorted y then x, continue row
   when none); an option previews inside the topmost line offering it (reverse walk through condition/gate
   true/false ports), else alone under an empty body; bubbles use `NpcBubbles.canvas(style, text)`, factored
   out of `show` without behaviour change. (A) In the popup (up to 900×560; side by side at ≥660 wide, else
   stacked) a `StyledPreview.Host` node renders the presentation's canvas at its real layout, pose-scaled to
   the pane width (label "62%" when shrunk) inside a `ScrollPanel`. The canvas is never added as a child (its
   parent stays null); `CanvasNode.render` in the popup's HUD context means `ScrollPanel.pushClip` scissors it
   and `VectorCanvas.draw`'s popup lift is skipped (the preview canvas has no popups). Rebuilt on text change,
   style pick and server lang keys (existing `langWatch`), `revealAll()` and never `tick()`ed, so no typewriter,
   sounds or open animation in the pane. Rows hover via the host's `onMouseMove`; `GraphEditorScreen`'s icon
   tooltip predicate also accepts nodes whose root is a host's canvas when the host is on the pick path.
   (B) ▶ preview opens `DialogPreviewScreen` (swapped in like `ItemPickScreen`; back/Esc restores the editor
   with the popup and syncs the picked style back): a small bar (style dropdown, replay, back, placement note)
   over the line drawn as the screen's backdrop — `DialogPlacements.screen` for screen/pinned,
   `resolveWorldAnchored` over the NPC for world_anchored (scaled live), centre at `uiFactor` for in_world, and
   `DialogPlacements.screen` for both world modes without an NPC as in play; dimmed only in the modes play shows
   in the blocking DialogScreen — ticked each frame (typewriter, char sounds, open animation), rows hovering, click/Enter/Space
   revealing, icon tooltips. Bubbles show as a real `CanvasOverlay` billboard above the NPC (hidden in
   `removed()`), or at the centre without an NPC. It previews the text as it was when opened.
