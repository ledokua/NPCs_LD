# Plan: Markdown text, a color picker and text sizes

**Status (2026-09-15): all three stages are done** and `./gradlew build` passes in both projects. As built:

- **Stage 1** (NPCs_LD core): as planned, see the CHANGELOG "Markdown text everywhere" entry. Notable deviations: D's
  canonical example is wrong as written (one `{/}` closes the innermost span), verification compares whether a
  placeholder sits in one node rather than a literal `brk` flag, and `Placeholders.resolve` is public for tests.
- **Stage 2** (VectorLib 0.2.3): `ColorPicker`, `Colors` HSV/hex helpers, `TextNode.runStyler`/`runScale`/
  `visibleCodepoints`, the measure cache plus `TextNode.invalidateLayouts()` and a `runStyler()` getter. Runs are cut
  at draw time rather than split in the layout.
- **Stage 3** (NPCs_LD rendering and editor): `client/dialog/TextSizes` registers the styler; `InlineIcons` keeps size
  carriers on glyphs (payloads), works in run units and lost `drawLine`/`lineHeight(Font, …)`; the history log draws
  cached `TextNode`s keyed on `ClientDialogState.historyVersion()`, the width, the language and the font options; the
  typewriter uses `visibleCodepoints` and `ComponentSlicer` is deleted; `NpcBubbles` needed no change. The toolbar is
  as in G, with its logic in `MarkdownEditing` (tested by `MarkdownEditingTest`). Additions: `MarkdownText.glyphs`
  (shown chars with source ranges and flags) and `MarkdownText.spans` (matched spans) feed the editing tools; the
  editor's source area keeps its selection when a toolbar button takes focus; the emphasis check falls back to
  rewriting the **whole** text canonically (not just the line), because spans may cross lines. Block glyph advances
  are not clamped in `InlineIcons` (the glyph is made before the wrap width is known); the layout's width cap and
  `fitBlock` keep blocks inside the wrap width.

Draft 2026-09-15, revised after an adversarial review (see [Review notes](#review-notes)). This plan swaps the `&`-code text for Discord-flavoured Markdown everywhere NPCs_LD shows
authored text, gives the text editor a real color picker (a new VectorLib widget), and adds text sizes: Discord headings
and inline `{size:}` spans, drawn by VectorLib's `TextNode` scaling runs of text. It is written so three implementers
working in parallel (see [J](#j-work-split)) write code that fits together. Every claim about the current code comes from
reading it. Every claim about vanilla comes from the 1.21.1 sources (NeoForge 21.1.233 merged sources) and the client
jar's `assets/minecraft/font/*.json`.

## Approved decisions

The user's decisions are final. Quoted as given:

1. **Markdown formatting for ALL text**: dialog line text and speaker, option text, bubble text, message action text
   (chat/action bar/title), NPC names, wait_for progress labels, and translation values used by `{t:key}`, so ONE lang key
   can hold a whole styled line (today "Hi i am \*Bram\*" needed two keys). `{t:}` values must be Markdown wherever the
   key is answered: server npc_lang tables (`config/npcs_ld/lang`, `ServerLang`), the server's built-in `Language`, and
   the client's resource-pack translations (the runtime currently falls back to `Component.translatable(key)` for keys
   the server doesn't know — the client must then parse that client translation as Markdown too, but only for
   `{t:}`-sourced keys, never for unrelated vanilla translatables like item names or `npcs_ld.dialog.continue`).
2. **Syntax**: Discord-flavoured inline Markdown, because it maps onto Minecraft's style set: `**bold**`, `*italic*`,
   `__underline__`, `~~strikethrough~~`, `||obfuscated||`, `***bold italic***`. Single `_underscores_` are NOT italic
   (snake_case ids, x_x). Markers must touch the text they wrap (opening marker followed by non-space, closing preceded by
   non-space). An unclosed marker stays literal. Backslash escapes: `\*`, `\_`, `\~`, `\|`, `\{`, `\#`, `\\`. Color spans use
   the placeholder brace family: `{#ff8800}text{/}`, 6 hex digits, case-insensitive, and colors nest with the Markdown
   styles. Other `{placeholders}` (`{player}`, `{t:...}`, `{item:#minecraft:logs|x12}`, `{image:...}`, `{key:...}`,
   `{player_head|32x32}`) are opaque tokens and are never parsed as Markdown inside. No lists, links, code spans or rules
   (they stay literal text).
3. **Hand-written JSON files use Markdown strings**: `"text": "Hi, I am {#ff8800}**Bram**{/}"` in every Component field
   that is serialized (DialogNode text/speaker, OptionNode text, BubbleNode text, MessageAction text, NpcData name). The
   editor saves Markdown strings too. A component Markdown can't express (a vanilla translatable with arguments,
   click/hover events, arbitrary fonts, insertion) is still encoded as a JSON component object, and objects still decode.
4. **Color picker**: a reusable VectorLib `ColorPicker` widget (saturation/value square, hue bar, hex field, preset
   swatches — NPCs_LD passes the 16 vanilla chat colors — and recent colors). In the NPCs_LD rich text editor ONE color
   button opening it replaces the 16 swatches. Picking wraps the selection in `{#hex}...{/}` (or inserts an empty span at
   the cursor).
5. **Text size** ("I would like to be able to change text size... or at least use #"). Both:
   a. Discord headings at the start of a line: `# ` large, `## ` medium, `### ` small heading, and Discord's `-# ` subtext
      (smaller, muted). The marker and its one space are consumed. The heading covers the rest of that line up to the
      newline and combines with inline Markdown and color spans inside it. `#` anywhere else (`{item:#minecraft:logs}`,
      `#1 fan`, `C#`) is literal. Sizes stay crisp with the pixel font where possible, and `-#` gets a muted color that an
      explicit color span overrides.
   b. Inline size spans in the brace family: `{size:1.5}text{/}`, closed by the same `{/}` as colors (`{/}` closes the
      innermost open span of either kind), nestable, with a sane range (the validator warns outside it and on malformed
      values).
   Sized text must wrap and align correctly and make its line taller (no overlap), and work with the typewriter, inline
   icons and blocks, shadows, obfuscated text, hover tooltips and non-Latin scripts (Ukrainian translations: Cyrillic
   must scale too). It renders in every TextNode surface: the dialog body, speech bubbles (their width), the history log,
   `StyledPreview` and the ▶ preview. One-line and vanilla-drawn surfaces decide per surface, the way block images do
   (`PlaceholderArgs.Surface`).

Standing rules for this work: no backward-compatibility shims. `&`-codes and `§`-codes are removed, not deprecated,
along with everything built only for them (`LegacyText`, `LegacyTextTest`, `TextEditor.activeCodes`, the 16 swatch
buttons, the `&r` button, and hints that mention `&`). Parse once per load or text change, never per frame. Server code
never loads `client/` classes. `GraphValidator` never throws. Codecs fail with clean `DataResult` errors. VectorLib
changes stay general-purpose, keep today's behaviour for callers that don't use them, and get headless tests and a
VectorLib CHANGELOG entry.

---

## Inventory (today's code)

### `LegacyText` and `&`/`§` handling

| Where | What it does today |
|---|---|
| `common/.../util/LegacyText.java` | `toComponent(String)` parses `&`/`§` codes and `&#RRGGBB`. `toLegacy(Component)` writes them back, or returns empty for non-literal components, click, hover, insertion or a font. |
| `common/src/test/.../util/LegacyTextTest.java` | round trips and "plain text stays a single literal" |
| `util/Placeholders.java:43` | `apply(String)`: `{t:}` value → `LegacyText.toComponent(...).getString()` (strips codes) |
| `util/Placeholders.java:111` | `withLangKeys`: a known `{t:}` value → `LegacyText.toComponent(applyPlain(value))` (placeholders are filled **before** parsing) |
| `dialog/GraphValidator.java:150` | progress label → `LegacyText.toComponent` for the LINE-surface placeholder checks |
| `client/editor/TextEditor.java:89,103,124,189,209` | source text in and out, plain preview, styled preview, ▶ preview |
| `client/editor/TextEditor.java:91-92,130-144,264-291,301-316` | `&` hints, B/I/U/S/X tools inserting `&l`… (labels use `§l` etc.), 16 `Swatch` color buttons, `&r` tool, `apply()`/`activeCodes()`, `Swatch` class |
| `client/editor/Inspector.java:184-210` | `component()`: an `&`-code single-line field plus ✎ when `toLegacy` succeeds, else a JSON field |
| `client/editor/Inspector.java:214-231` | `extractButton`: `raw = toLegacy(value)`, sent as one lang value |
| `client/editor/Inspector.java:289-290` | speaker field: `getString()` in, `Component.literal(s)` out (drops formatting today) |
| `client/editor/Inspector.java:764-786` | `legacyComponentField` (✎ for a message text) |
| `client/editor/Forms.java:320-321` | message action `text` form field |
| `client/editor/FormFields.java:88-95` | `COMPONENT` field kind ✎ |
| `client/editor/NpcPanel.java:139-143` | name field, label "name (&-codes work · Enter applies)" |
| `client/editor/LangKeyPicker.java:43-44` | server values shown through `LegacyText.toComponent` |
| `client/editor/LangKeys.java:148` | `entry` replaces `\n` with a space in the stored text **before** anything parses it |
| `dialog/ServerLang.java:35` (javadoc) | "Values may use `&`-codes" |
| `README.md:52,360,396` | `&`-color codes, `&#RRGGBB`, "`&`-codes for color", "Name (`&`-codes)" |
| `API.md:86` | "`COMPONENT` (&-code text + the rich text editor)" |
| CHANGELOG `## Unreleased` | no entry describes `&`-codes (nothing to rewrite, only additions) |
| lang json, bundled datapack/resource JSON | no `&`/`§` codes |

`§` also appears in editor chrome strings (`NodeWidget`, `EntryWidget`, `EquipmentPanel`, `PosePanel`, `ItemPickScreen`,
`KeyReference`, `LangKeyPicker:73`, `TextEditor` button labels). Those are fixed UI labels drawn through vanilla's
built-in legacy formatting, not authored text, and nothing was built for them. They are out of scope except the
`TextEditor` toolbar labels, which stage 3 rewrites anyway. See [Out of scope](#out-of-scope).

### Serialized `Component` fields (every one uses `ComponentSerialization.CODEC`)

| Field | Codec site | Carried by |
|---|---|---|
| `DialogNode.text`, `DialogNode.speaker` (optional) | `dialog/node/DialogNode.java:42-43` | dialog JSON (datapack, `DialogManager.ops()` = RegistryOps over JsonOps), editor `Open`/`Save` payloads (graph JSON string) |
| `OptionNode.text` | `dialog/node/OptionNode.java:26` | same |
| `BubbleNode.text` | `dialog/node/BubbleNode.java:30` | same |
| `MessageAction.text` | `dialog/action/MessageAction.java:22` | same |
| `NpcData.name` (default `literal("NPC")`) | `npc/NpcData.java:37` | presets (JSON), entity sync + save via **NbtOps** (`NpcEntity.encode/decode`), `UpdateNpc` payload (JSON string) |
| `WaitForNode.progress_label` | `dialog/node/WaitForNode.java:59` | a **String** (`Codec.STRING`), turned into a component at runtime |

Network payloads carry already-resolved components with `ComponentSerialization.STREAM_CODEC`
(`DialogPayloads.OptionView.text`, `DialogView.speaker/text`, `NpcBubble.text`, `WaitProgress.label`). They are not
authored text and stay vanilla. The stream codec keeps every `Style` field, insertion included.

### Strings and components that become display text

- **Server**: `DialogSession:800-804` runs option, speaker and body through `Placeholders.apply(Component)`. The speaker
  defaults to `npc.getDisplayName()`. `DialogSession:532-537` runs the progress label as `Component.literal(label)` →
  `Placeholders.apply`. `MessageAction.execute` calls `ItemPlaceholders.toChat(Placeholders.apply(...))`, which vanilla
  then renders. `ServerDialogContext:42` fills commands with `Placeholders.apply(String)`. `NpcEntity.setData` calls
  `setCustomName(data.name())` and `getName()` returns `data().name()`, which vanilla nameplates draw.
  `NpcCommands:64-69` has `spawn <name>` (greedy string → literal) and `set name` (`ComponentArgument`).
- **`{t:}`**: `Placeholders.withLangKeys` asks npc_lang (`ServerLang.lookup`) and otherwise emits
  `Component.translatable(key)`. `Placeholders.apply(String)` asks npc_lang, then `Language.getInstance()`.
  `Placeholders.preview` uses `LangKeys::server` (the editor's fetched table). Server values go out raw in
  `EditorServer.sendLang` → `LangKeys.onTable`.
- **Client passes**: `ClientKeyText.apply(view|text, blocks, itemLight)` = `keys()` (flattens via `visit` when `{key:`
  appears) then `InlineIcons.apply` (flattens via `visit`, splits placeholders into glyph pieces). It is called from
  `ClientDialogState.handleUpdate:88` (a view: speaker and options with `blocks=false`), `handleWaitProgress:368`
  (`false`), `choose:379` (history option, `false`), `NpcBubbles.show`, `StyledPreview.build:94,125` and
  `TextEditor.preview`. `ComponentSlicer.head` (typewriter) visits and re-appends literal runs with their style.
  `length = getString().length()`.
- **Editor**: `LangKeys` (server table + client lang files), `LangKeyPicker`, `Inspector.extractButton`, `FormFields`,
  `Forms`, `NpcPanel`, `TextEditor`, `StyledPreview`, `DialogPreviewScreen`. `NodeWidget` shows `getString()`.

### Drawing

- **VectorLib `TextNode`** (whole file read). `height()`/`width()` call `font.split(text, maxWidth/scale)` on every call.
  `draw()` splits, then for each `FormattedCharSequence` line calls one `font.drawInBatch` at `(x, y)` with the node
  color. The line height is `font.lineHeight` (9), or taller where an `InlineRenderer` marked glyph asks
  (`lineHeight(node, style)`). `drawInline` walks glyphs with `splitter.stringWidth(codepoint)` advances and calls
  `InlineRenderer.draw(ctx, node, style, x, y, advance, Line)`. Ellipsis mode uses `font.substrByWidth`. The hook is a
  single static consumer, and without one text measures and draws "exactly as before".
- **Outside TextNode**: `DialogScreen.renderHistoryPanel` rebuilds `historyLines` every frame with `font.split`, draws
  with `g.drawString`, and draws icons with `InlineIcons.drawLine` plus `InlineIcons.lineHeight(Font, line, wrap)`.
  `InlineIcons.renderTooltip` draws vanilla item tooltips (hit rects recorded from the pose). Nothing else in NPCs_LD
  draws authored text outside TextNode. Vanilla draws the chat, action bar, title and the nameplate.
- **Surfaces inside TextNode**: `DialogPresentation` body (wrapping, typewriter), speaker (one line, tab width from
  `font.width`), option rows (one line, fixed row height), progress label (one line); `NpcBubbles.canvas` (wrapping, the
  bubble size from `text.width/height`); `TextEditor` plain preview; `StyledPreview.Host`; `DialogPreviewScreen`;
  `LangKeyPicker` secondary (`Button` → ellipsized single line).

### Validator and tests

- `GraphValidator.textProblems(text, surface)` runs Item, Image and PlayerHead placeholder problems. Surfaces: dialog
  text and bubble → `BLOCKS`; speaker, option and progress label → `LINE`; message → `CHAT`. `PlaceholderArgs.Surface`
  carries `blockProblem`/`lightProblem`.
- `FormatDocTest` checks codec keys via `MapCodec.keys()`. A codec swap that keeps `fieldOf("text")` keeps the keys.
  `PlaceholderDocsTest` checks that every `PlaceholderCatalog` token is in FORMAT.md and README (the catalog is
  unchanged). `DialogGraphCodecTest.sample()` uses `Component.literal("Hi there")` and
  `Component.translatable("npcs_ld.option.yes")`. `BundledDialogsTest` and `ExampleFilesTest` require no errors, and no
  warnings for the tutorial and the example.

### Bundled JSON that would change meaning under Markdown

A script walked every JSON string in `common/src/main/resources`, `docs/examples`, `docs/example-presets` and the
loader resources, looking for `*`, `__`, `~~`, `||`, `\`, a leading `#`/`-#`, `{#`, `{/` or `{size`. **Nothing authored
changes meaning.** The hits are style colors (`"#F0F0F0"`), a `wait_for` block tag (`"#minecraft:logs"`, not text) and
`fabric.mod.json` `"*"`. The npc_lang tables (en_us, uk_ua) are plain. Several texts are JSON objects that Markdown can
express (`example_farmer.json` gold, italic and green texts; `placeholder.json` gray; `mentor.json` plain objects and
the preset name `light_purple`; `guide.json`). Stage 1 converts them to Markdown strings (see [F](#f-call-sites)).

### Vanilla facts this plan relies on (checked in the sources)

- `FontManager.getFontSetCached(id)` returns `fontSets.getOrDefault(id, missingFontSet)`, so **an unknown font id draws
  missing-glyph boxes** in every vanilla surface.
- `Style.applyTo(parent)`: each field is the child's when non-null, else the parent's (insertion included).
  `TextColor.equals` compares only the RGB value. `Style.getFont()` returns `DEFAULT_FONT` when unset.
- Rendering and width ignore `insertion` entirely. Vanilla uses it only for shift-click in chat, which inserts the
  string into the chat box.
- `new StringSplitter(WidthProvider)` is public. `WidthProvider.getWidth(int codepoint, Style)`. `Font.split` =
  `splitter.splitLines(text, width, Style.EMPTY)` then `Language.getVisualOrder`. `StringSplitter.headByWidth` exists.
- `Font.lineHeight` is the constant `9`. The default font = `include/space` + `include/default` (bitmap `ascii.png`
  ascent 7, `nonlatin_european.png` ascent 7 **(Cyrillic)**, `accented.png` height 12 ascent 10) + `include/unifont`
  (hex glyphs). Glyphs share a baseline 7 px below the line top, so `accented.png` glyphs (Ї Й Ґ ї й ґ Ё É …, ascent 10)
  already reach 3 px above the line top at 1×.
- `Minecraft.updateFontOptions` (Force Unicode Font, Japanese glyph variants) reloads the font sets **without** a new
  `Language` instance.
- `MessageAction` delivers through `sendSystemMessage`, `displayClientMessage(…, true)` and `ClientboundSetTitleTextPacket`.
  NPCs_LD already has its own S2C payloads (`DialogNetwork.sendToPlayer`; types registered in `NpcsLdFabric` /
  `NpcsLdNeoForge`, receivers in `NpcsLdFabricClient` / `NeoForgeClientPayloads`, e.g. `NpcBubble`).
- VectorLib's `NumberField` holds whole numbers only (`long`). `Slider` takes a `double` range and step.
- `Font.StringRenderOutput` takes the alpha from the color argument for every glyph, styled colors included (`this.a`).
  `adjustColor` forces alpha to 0xFF when `(color & 0xFC000000) == 0`.
- `TranslatableContents` has `fallback` (serialized as `"fallback"`, used as `language.getOrDefault(key, fallback)`).
- `Entity.getDisplayName()` wraps `getName()` and sets the entity UUID as insertion on the outer style.

---

## A. Grammar and parser

New server-safe class `net.ledok.npcsld.util.MarkdownText` (common, no client imports):

```java
public final class MarkdownText {
    public static Component parse(String markdown);               // never throws, never fails
    public static Optional<String> serialize(Component text);     // D
    public static String escape(String plain);                    // serialize(Component.literal(plain)).orElseThrow()
    public static String plain(String markdown);                  // parse(markdown).getString(): formatting stripped
    public static final Codec<Component> CODEC;                   // E
    public static List<String> problems(Component text, PlaceholderArgs.Surface surface); // F, validator
    /** Matched emphasis in one source string, for editing tools (G): the flag and the source ranges of the
     *  marker chars step 4 consumed for it. */
    public record Emphasis(Flag flag, int openStart, int openEnd, int closeStart, int closeEnd) {}
    public enum Flag { BOLD, ITALIC, UNDERLINE, STRIKETHROUGH, OBFUSCATED }
    public static List<Emphasis> emphasis(String markdown);
}
```

### A.1 Steps

0. **Normalize** `\r\n` and lone `\r` to `\n`.
1. **Headings, per line.** At the start of every line (text start or right after `\n`), exactly `# `, `## `, `### ` or
   `-# ` (marker plus **one** space) is a heading marker and is removed. A second space belongs to the content. The line
   gets heading `H1`/`H2`/`H3`/`SUB`. Anything else is not a heading: `#Title`, `####  x`, `- # x`, `#` mid-line, `\# x`,
   or a marker after leading spaces.
2. **Tokenize** the remaining text left to right (positions refer to source characters):
   - `\` followed by one of `\ * _ ~ | { #` → an ESCAPED literal of that char (never a delimiter, never starts a token).
     `\` before anything else, or at the end, is a literal backslash.
   - `{` → try, in order, anchored at this position:
     - `\{#([0-9a-fA-F]{6})\}` → COLOR_OPEN(rgb)
     - `\{size:(\d{1,4}(?:\.\d{1,4})?)\}` → SIZE_OPEN(value) (any plain decimal; the range is checked by the validator
       and clamped when drawn, so `{size:100}` gets a range message, not a "malformed" one)
     - `\{/\}` → CLOSE
     - the opaque placeholder `\{[A-Za-z_][A-Za-z0-9_]*(?::[^|{}\s]+)?(?:\|[^|{}\n]*)*\}` → OPAQUE, one atomic literal. This
       covers `{player}`, `{x}`, `{t:k}`, `{key:k}`, `{item:#minecraft:logs|x12}`, `{image:ns:p|64x64|center}`,
       `{player_head|32x32}`, and also malformed `{size:big}`, which then stays literal.
     - otherwise a literal `{`.

     Use precompiled `Pattern`s with `matcher.region(i, n).lookingAt()`, only at `{` positions.
   - A maximal run of one of `* _ ~ |` → a DELIM candidate. `*` runs of length 1, 2 or 3 are `I`, `B` or `BI`; longer runs
     are literal. `_` runs of exactly 2 are `U`, other lengths literal (so `x_x`, `snake_case`, `___x___` stay literal).
     `~` runs of exactly 2 are `S`, `|` runs of exactly 2 are `O`, other lengths literal. Flanking is judged in step 4,
     after step 3 has matched the spans.
   - `\n` → NEWLINE. Anything else → a literal char.
3. **Brace spans, whole text** (a pre-pass over the tokens, a stack that does not reset at newlines). COLOR_OPEN and
   SIZE_OPEN push. CLOSE pops the innermost open span of either kind. A CLOSE with an empty stack becomes the literal text
   `{/}`. Openers still open at the end become their literal text (`{#ff8800}`, `{size:2}`) and style nothing (an
   unclosed span stays literal, like an unclosed Markdown marker). A character's color is the innermost matched color
   span around it and its size value the innermost matched size span. They are independent: closing a size span doesn't
   end an outer color.
4. **Emphasis, per line** (a delimiter stack cleared at every NEWLINE; leftover openers become literal).
   **Flanking** looks past the span tokens step 3 **matched** (COLOR_OPEN, SIZE_OPEN, CLOSE) to the nearest content token
   on the same line. Content is everything else: text, ESCAPED, OPAQUE, other DELIM runs, and span tokens step 3
   literalized. **canOpen** = such a token follows the run and its first char is not whitespace
   (`Character.isWhitespace`). **canClose** = such a token precedes the run (the heading marker is not content) and its
   last char is not whitespace. A delimiter that can do neither is literal. So `**{#ff0000} a{/}**` stays literal (the bold
   would start with a space, which the serializer could never write) and `**{#ff0000}a{/}**` is bold. For each DELIM:
   1. If canClose, search the stack from the top for a compatible opener of the same family:
      - `U`/`S`/`O`: the same kind.
      - `*` family: equal lengths, or either side of length 3 and the other of length 1 or 2. `1` against `2` is
        incompatible and the search goes on deeper.
   2. On a match, `k` = min(opener length, closer length) chars are consumed from the **inner** side of both (the
      opener's rightmost, the closer's leftmost). `k=1` → italic, `k=2` → bold, `k=3` → bold+italic, and `U`/`S`/`O` → their
      flag. The flag covers every character strictly between the consumed marker chars. Every opener above the matched
      one on the stack is discarded (literal), so emphasis always nests properly. An opener with chars left stays on the
      stack. A closer with chars left tries again (step 1). If it still has chars left and can open, it is pushed; else
      they are literal.
   3. No match: push it if canOpen, else literal.

   Markers never pair across a newline. Unclosed markers are literal. Emphasis is independent of spans, so
   `**{#f00}a**{/}` works.
5. **Build**. Each surviving literal char (text, escaped, opaque token chars, literalized markers and spans) gets a
   `Style`: `Style.EMPTY` + `withBold(true)`/`withItalic(true)`/`withUnderlined(true)`/`withStrikethrough(true)`/`withObfuscated(true)`
   where applied (**unset flags stay `null`**, so the text inherits when spliced into a styled run), `withColor(TextColor.fromRgb(rgb))`
   from the innermost color span, and the size carrier from [B](#b-carrying-a-size) when the line has a heading or the
   char sits in a size span.
   **`\n` never carries any style** (no span, emphasis or heading). Consecutive chars with equal styles merge into one
   `Component.literal(run).withStyle(style)`, **except an ESCAPED `{`**, which is always its own literal node and never
   merges with a neighbour. Every placeholder pass works per literal node or `visit` segment (`Placeholders.apply` /
   `fillPlain`, `ItemPlaceholders.toChat`, `ClientKeyText.keys`, `InlineIcons.apply`), so `\{player}` can never be seen
   as `{player}` and stays literal on every side. Every tree rewrite in this plan (`TextSize.strip`,
   `ClientLangText.resolve`, `fillPlain`, `ComponentSlicer.head`) keeps node boundaries; stage 1 verifies each of those
   passes really works per segment and fixes any that joins segments first.

   Output shape:
   - no chars → `Component.empty()`
   - exactly one run with `Style.EMPTY` → that literal itself (no root, so `parse("Hi").equals(Component.literal("Hi"))`
     and `DialogGraphCodecTest` samples keep their shape)
   - otherwise `Component.empty()` with the runs appended as siblings

   There are never empty literals and never nested children. `ComponentSlicer` (visits runs), `Placeholders` (literal
   children), `ClientKeyText.keys` and `InlineIcons.apply` (both `visit`) all keep working. An opaque token can never be
   split across runs (nothing can open or close inside it), so placeholder regexes always see a whole token in one run.

Cost: one pass plus stacks, O(n), with regexes only at `{`.

### A.2 Edge cases (tests in `MarkdownTextTest`)

Notation: `"x"[B,I,U,S,O,c=#rrggbb,s=value,h=H1]` is a run. `lit` means the whole result is one unstyled literal.

| # | Input | Output |
|---|---|---|
| 1 | `Hi` | lit `Hi` (a bare literal, no root) |
| 2 | *(empty)* | `Component.empty()` |
| 3 | `**bold**` · `*it*` · `***bi***` | `"bold"[B]` · `"it"[I]` · `"bi"[B,I]` |
| 4 | `__u__` · `~~s~~` · `\|\|o\|\|` | `"u"[U]` · `"s"[S]` · `"o"[O]` |
| 5 | `**a *b* c**` | `"a "[B]` `"b"[B,I]` `" c"[B]` |
| 6 | `*a **b** c*` | `"a "[I]` `"b"[I,B]` `" c"[I]` |
| 7 | `***a** b*` | `"a"[B,I]` `" b"[I]` (BI opener split: 2 for bold, then 1 for italic) |
| 8 | `***x*` | `"**"` `"x"[I]` (the leftover `**` is literal at line end) |
| 9 | `**a *b** c*` | `"a *b"[B]` `" c*"` (the `*` opener between is discarded; the last `*` has no opener) |
| 10 | `*a**b*` | `"a**b"[I]` |
| 11 | `**a __b** c__` | `"a __b"[B]` `" c__"` |
| 12 | `__a **b** c__` | `"a "[U]` `"b"[U,B]` `" c"[U]` |
| 13 | `**a**__b__` | `"a"[B]` `"b"[U]` (adjacent markers) |
| 14 | `a**b**c` | `"a"` `"b"[B]` `"c"` (markers inside a word are allowed) |
| 15 | `snake_case_id` · `x_x` · `_it_` · `___x___` | lit, unchanged |
| 16 | `** not**` · `**not **` · `**unclosed` | lit, unchanged |
| 17 | `**Hi!**,` · `(*see*)` | `"Hi!"[B]` `","` · `"("` `"see"[I]` `")"` (punctuation is non-space) |
| 18 | `\*\*x\*\*` · `\\**x**` · `C:\dir` | lit `**x**` · `"\"` `"x"[B]` · lit `C:\dir` |
| 19 | `**{player}**` | `"{player}"[B]` |
| 20 | `{image:a__b__c}` · `{t:a**b}` | lit, unchanged (opaque) |
| 21 | `**{t:a**b}` | lit `**{t:a**b}` (the `**` inside the token is not a closer) |
| 22 | `{#FF8800}**Bram**{/}` | `"Bram"[B,c=#ff8800]` |
| 23 | `{#ff8800}a {size:2}b{/} c{/}` | `"a "[c]` `"b"[c,s=2]` `" c"[c]` |
| 24 | `{size:2}{#f00000}a{/}b{/}` | `"a"[s=2,c=#f00000]` `"b"[s=2]` |
| 25 | `{#bad}x` · `{#ff88}x{/}` | lit `{#bad}x` · lit `{#ff88}x{/}` (validator: bad color, stray `{/}`) |
| 26 | `{#ff8800}x` | lit `{#ff8800}x` (unclosed; validator warns) |
| 27 | `x{/}` | lit `x{/}` (stray; validator warns) |
| 28 | `{#ff0000}{/}` | `Component.empty()` (an empty span makes no literal) |
| 29 | `{size:big}x{/}` · `{size:.5}x{/}` | lit (opaque + stray; validator: malformed size, stray `{/}`) |
| 30 | `{size:9}x{/}` · `{size:100}x{/}` · `{size:1.50}x{/}` | `"x"[s=9]` · `"x"[s=100]` (validator: out of range, drawn at 4) · `"x"[s=1.5]` (value normalized) |
| 31 | `**a\nb**` | lit `**a\nb**` |
| 32 | `# Title` · `#  Title` | `"Title"[h=H1]` · `" Title"[h=H1]` |
| 33 | `#Title` · `#1 fan` · `C# rocks` · ` # x` · `\# x` · `#### x` · `- # x` | lit (the `\#` one reads `# x`) |
| 34 | `## a **b**\nbody` | `"a "[h=H2]` `"b"[h=H2,B]` `"\nbody"` |
| 35 | `-# small` | `"small"[h=SUB]` |
| 36 | `# {#f00000}red\nnext{/}` | `"red"[h=H1,c]` `"\n"` `"next"[c]` (the span continues past the heading line) |
| 37 | `{#f00000}# x{/}` | `"# x"[c]` (the `#` is not at line start) |
| 38 | `# ` · `# \nx` | `Component.empty()` · lit `\nx` |
| 39 | `# {size:1.5}x{/}` | `"x"[h=H1,s=1.5]` (the span wins for scale; see B) |
| 40 | `a\r\nb` | lit `a\nb` |
| 41 | `**Привіт**, {npc}` | `"Привіт"[B]` `", {npc}"` |
| 42 | `**{#ff0000} a{/}**` · `{#ff0000}**a {/}**` · `**a {/}**` · `**{#ff0000}a{/}**` | `"**"` `" a"[c]` `"**"` · `"**a "[c]` `"**"` (flanking skips the matched span tokens, so both bolds would touch a space and stay literal) · `"a {/}"[B]` (an unmatched `{/}` is literal content; validator: stray `{/}`) · `"a"[B,c=#ff0000]` |
| 43 | `\{player}` | `"{"` `"player}"`: two unstyled literal nodes; no placeholder pass fills it |
| 44 | `{**player**}` | `"{"` `"player"[B]` `"}"` |
| 45 | `# Їжак` | `"Їжак"[h=H1]` (accented glyphs, see C step 4) |

---

## B. Carrying a size

### Options against vanilla

| Carrier | Survives placeholders / `font.split` / network / slicer | What vanilla does with it | Conflicts |
|---|---|---|---|
| Reserved font id `npcs_ld:size/150` | yes (`Style.font`) | an unknown id draws **missing-glyph boxes** (`getFontSetCached` → `missingFontSet`) in chat, nameplates and tooltips unless a font JSON exists per value (`reference` → `minecraft:default`), so sizes must be quantized to shipped files | `InlineIcons` glyphs need `npcs_ld:inline` as their font. Authored fonts can't be sized. |
| **`Style.insertion`** `npcs_ld:size\|…` | yes: `applyTo` keeps it child-over-parent, `ComponentSerialization` codec and stream codec write it, `FormattedCharSequence` keeps the style | **ignored for drawing and width**, so vanilla shows normal-size text. Chat shift-click would insert the string (stripped before chat anyway). | `InlineIcons` payloads also use insertion → solved with a payload suffix (below). An authored insertion can't combine with a size → that component stays JSON. |
| Click event hack (`CHANGE_PAGE` value) | yes | vanilla chat makes it clickable | abuses a typed field; breaks in later versions |
| Side table outside the component | no (lost through network and `Placeholders`) | — | — |

**Decision: insertion.** It needs no resource files, takes any value, is invisible to vanilla drawing, and travels
everywhere a style does.

### Format (`net.ledok.npcsld.util.TextSize`, common, server-safe)

```
insertion := "npcs_ld:size|" heading "|" value [ ";" payload ]
heading   := "" | "h1" | "h2" | "h3" | "sub"
value     := "" | canonical decimal ("1.5", "2", "0.75") — as written (normalized), not clamped
```

At least one of heading and value is non-empty. The optional `;payload` lets another consumer keep its own insertion on
a sized glyph (stage 3: `InlineIcons`).

```java
public final class TextSize {
    public enum Heading {
        H1("#", 2f), H2("##", 1.5f), H3("###", 1.25f), SUB("-#", 0.75f);
        public String marker(); public float scale(); public String id(); // "h1".."sub"
    }
    public record Size(@Nullable Heading heading, @Nullable String value) {
        public float scale();      // value parsed and clamped to [MIN, MAX] when present, else heading.scale()
        public boolean muted();    // heading == SUB
        public boolean outOfRange();
    }
    public static final String PREFIX = "npcs_ld:size|";
    public static final float MIN = 0.5f, MAX = 4f;
    public static Optional<Size> of(Style style);                       // parse of style.getInsertion(), cached
    public static Style with(Style style, @Nullable Size size);         // set or clear the carrier, keep any payload
    public static Style withPayload(Style style, String payload);       // carrier (if any) + ";" + payload
    public static @Nullable String payload(@Nullable String insertion); // the insertion minus the carrier; null if nothing
    public static boolean any(Component text);
    public static Component strip(Component text);   // structural: drop carriers (payloads kept); same instance if none
    public static @Nullable Size merge(@Nullable Size parent, @Nullable Size child); // heading and value: child's, else parent's
    public static Component splice(Component value, Style parent);  // value runs with own carriers get merge(parent, own)
    public static String canonicalValue(String written); // BigDecimal.stripTrailingZeros().toPlainString()
}
```

`of` caches parses in a `ConcurrentHashMap<String, Optional<Size>>`, only for strings starting with `PREFIX`, so a
per-glyph lookup during layout is a hash hit. Other insertions return empty at once.

**`strip` is structural, never a flatten.** A `visit`-based flatten would resolve `TranslatableContents` through the
server's `Language` (`getOrDefault(key, fallback)`) and bake a `{t:}` marker into the key or the server's English, so the
client resource-pack fallback of decision 1 would never run. `strip` rebuilds only nodes whose subtree holds a carrier:
the same `contents` object (a `TranslatableContents` keeps key, fallback and args; component args are stripped the same
way), the same siblings in order, and a `Style` whose insertion is `payload(insertion)`. A subtree without a carrier is
returned as the same instance. `TextSizeTest`: a `translatable` next to a sized literal survives `strip` with its
`TranslatableContents` intact, and a carrier-free text returns the same instance.

### Rules

- **Headings and spans share one carrier and stay distinct**: `h1||` is a heading, `|1.5` a span, `h1|1.5` a span inside
  a heading line. The effective scale is the span value when present, else the heading scale (the innermost explicit
  size wins; nested `{size:}` spans don't multiply). Muting belongs to the heading and survives a size span inside `-#`.
- **Merging across `{t:}`**: `applyTo` alone would let a spliced run's carrier replace the parent's whole carrier, so
  `-# {t:x}` with a value holding `{size:2}` would lose the muting. Every splice (`Placeholders.withLangKeys`/`fillPlain`
  and `ClientLangText.resolve`) therefore goes through `TextSize.splice(value, parentStyle)`: a value run with its own
  carrier gets `merge(parent, own)` (heading: the run's, else the parent's; value: the run's, else the parent's), and a
  run without one simply inherits. So `-# {t:x}` + `{size:2}a{/}` → `sub|2` (2×, muted); `{size:1.5}{t:greet}{/}` + `# Hi`
  → `h1|1.5` (1.5×, the explicit span value beats a heading, the same rule as `# {size:1.5}x{/}`); a translation without
  its own size inherits `|1.5`. Merged carriers exist only at runtime and are never serialized.
- **Vanilla surfaces never see carriers**: they are stripped before chat, action bar, title (client-side, after the
  `NpcMessage` payload) and nameplates (F). If one slipped through, vanilla would draw normal-size text, and only a chat
  shift-click would reveal the string.

### Heading sizes (VectorLib gets them as scales; a color mute for `-#`)

| Marker | Scale | Why |
|---|---|---|
| `#` | 2× | An integer multiple: every font pixel becomes exactly 2×2 wherever 1× is crisp. |
| `##` | 1.5× | Crisp at even GUI scales (2 → 3 px, 4 → 6 px per font pixel), the common ones. |
| `###` | 1.25× | Crisp at GUI scale 4 (5 px). At 2 the half-pixel unevenness is least visible at this small step, which matches Discord's small-heading ratio. |
| `-#` | 0.75×, color muted 40% toward grey | 6-px glyphs are still legible. Crisp at GUI 4 (3 px). Below ~0.7 the 1-px strokes of the pixel font start to vanish. |

Dialog canvases already scale by `DialogPlacements.uiFactor()`, the style's body scale and world placement, so perfect
crispness can't be guaranteed even at 1×. These ratios are the best compromise. Headings are **not** implicitly bold:
authors write `# **Title**` (Markdown stays a direct mirror of the style set).

**The muted color for `-#`** is the node's text color with its RGB blended 40% toward mid-grey `0x808080`. The alpha
bits are left exactly as the caller gave them, so the text stays opaque. White becomes `#cccccc`, and parchment's dark
brown lightens toward grey, so subtext reads as secondary on both panels. It is a color, not an opacity, for two
reasons. With `shadow=true` (dialog body, history log) vanilla draws the shadow and the glyph at the call's alpha, so a
partial alpha lets the shadow show through as a smear. And multiplying the alpha of a caller's `0xRRGGBB` color (alpha
0, which vanilla forces opaque) would make it nearly invisible. Vanilla draws a run that has a `Style` color in that
color and ignores the call's RGB, so an explicit color (`-# {#ff0000}x{/}`, or an inherited one) is automatically
**not** muted. Nothing is stored, so the serializer has nothing to recognize. It is applied at draw time through
VectorLib's run mute (C/H2). Where carriers are stripped (one-line and vanilla surfaces), subtext shows at normal size in
the normal color, and `Surface.sizeProblem` says so (F).

### Size range

`[0.5, 4]`. `{size:}` values outside it are kept in the carrier (so the file round-trips), clamped when drawn and reported
by the validator. Malformed values never become carriers (A: they stay opaque literal text).

---

## C. Rendering sized text

### Options

**(ii) Font providers with bigger bitmap glyphs: rejected.**
- Bitmap providers can be enlarged with `height`, but the `unihex` provider (unifont) has no scale.
- `Font.lineHeight` is the constant 9, so taller glyphs overlap the next line and `font.split` knows nothing of line
  heights.
- 1.25× and 1.5× bitmap heights resample texels unevenly.
- Every size needs a font JSON, which rules out free `{size:}` values.
- It needs the font id as carrier, which B rejects.

**(i) Per-run scaling in VectorLib `TextNode`: chosen.** Each run of equal scale is drawn with vanilla
`font.drawInBatch` under a scaled pose. Vanilla then does all glyph work: ascii, `accented`, **`nonlatin_european`
(Cyrillic)**, unifont fallbacks, bold offsets, shadows (their 1-px offset scales with the run), obfuscated (a random
same-width glyph per draw), underline and strikethrough. Wrapping reuses vanilla's own line breaker with a scaled width
provider, so unscaled text breaks exactly as `font.split` breaks it.

**Vanilla chat, action bar, title and nameplates** don't go through TextNode. Carriers are stripped before they get
there and the text is drawn at normal size, with a validator warning for message texts (F).

### Layout (VectorLib, used when some run has scale ≠ 1 or mute ≠ 0, or while `visibleCodepoints` hides part of the text)

New package-private final class `net.ledok.vectorlib.client.canvas.TextLayout`, pure and headless-testable:

```java
static TextLayout build(FormattedText text,
                        StringSplitter.WidthProvider base,            // font glyph advance, unscaled
                        Function<FormattedText, FormattedCharSequence> visualOrder, // Language.getInstance()::getVisualOrder
                        TextNode.RunStyler styler,
                        @Nullable MarkedHeights marked,               // InlineRenderer.matches/lineHeight adapter, may be null
                        int budget,       // wrap width in the node's unscaled units (maxWidth / node scale), 0 = no wrap
                        boolean ellipsis,
                        float ellipsisWidth);
record Run(FormattedCharSequence glyphs, int firstCodepoint /*logical index in the whole text*/, int codepoints,
           float x, float top, float scale, float mute, float width /*scaled*/, boolean marked) {}
record Line(float width, float top, float height, float ascent, List<Run> runs, boolean tall) {}
float width(); float height(int lineSpacing); List<Line> lines();
```

1. **Scaled splitter**: `new StringSplitter((cp, st) -> base.getWidth(cp, st) * styler.scale(st))`.
2. **Lines**:
   - `budget > 0 && !ellipsis` → `splitLines(text, budget, Style.EMPTY)` (vanilla word breaking and `\n`).
   - `budget <= 0` → a single line, as today's `getVisualOrderText()`, where a `\n` doesn't break.
   - `ellipsis` → the whole text if its scaled width ≤ budget, else `headByWidth(text, budget - ellipsisWidth, Style.EMPTY)`
     plus `"…"` in `Style.EMPTY`.
3. **Runs**: per line, `visualOrder.apply(line)` is walked with `accept`. Consecutive glyphs with equal `(scale, mute)`
   form a run: codepoints, styles and logical codepoint indices are collected into arrays and wrapped as a
   `FormattedCharSequence` lambda. The run's unscaled width = Σ `base`, and its `x` advances by `width * scale`. A run
   is also split where a partial reveal would cut it (below), so clipping only ever drops whole runs from a sub-array.
4. **Line metrics** (`BASELINE = 7`, `LINE = 9`, i.e. `font.lineHeight`, `ACCENT = 3`, the px `accented.png` glyphs rise
   above the line top at 1×), with `sMax` = the largest run scale on the line (1 for an empty line):
   - `reserve = ACCENT * max(0, sMax - 1)`: a sized line reserves the extra overhang above it, so Ї/Й/Ґ in a `#` heading
     reach no further above the line top than at 1× and never over the previous line
   - `ascent = max(BASELINE * s) + reserve` over runs (7 for an empty line)
   - `textHeight = max(LINE * s) + reserve` (9 for an empty line)
   - `height = max(textHeight, max over marked glyphs of marked.lineHeight(style) * s)`
   - `tall` = a marked glyph made it taller than `textHeight`
5. **Run top**: `lineTop + ascent - BASELINE * s`, so baselines align. A run holding a marked glyph that asked for a
   taller line sits at `lineTop` (today's "text sharing a taller line stays at its top").
6. **Totals**:
   - `width` = the widest line, or `budget` if a line is `tall` and budget > 0 (today's rule); with `budget > 0` it is
     **capped at `budget`**, so a marked block glyph whose scaled advance exceeds the wrap width can't widen a bubble past
     its `maxWidth` (the glyph is clamped in `InlineIcons` too, below)
   - `height(lineSpacing)` = Σ heights + (lines-1) × lineSpacing

   Both are in unscaled node units; the node multiplies by its own scale.

### `TextNode` changes (details in H2)

- A `RunStyler` hook plus a **layout cache that covers the plain path too**:
  - The cache is rebuilt lazily on the first `height`/`width`/`draw` after `text`/`maxWidth`/`scale`/`ellipsis` change,
    or when any part of its key differs: `Language.getInstance()` (a resource reload injects a new `ClientLanguage`),
    the registered styler instance, and the font options `options.forceUnicodeFont().get()` and
    `options.japaneseGlyphVariants().get()` (`Minecraft.updateFontOptions` reloads glyphs without a new `Language`).
    Checking the key costs a few reference and boolean compares per call.
  - On (re)build the node visits its text once. If no run has scale ≠ 1 or mute ≠ 0 (or there is no styler) it stores
    the `font.split` lines (or the clipped ellipsis line), their per-line heights, the total height and the width: the
    same values today's code computes, now once per change instead of in every `height`, `width` and `draw` call. `draw`
    keeps today's per-line `drawInBatch` and `drawInline` over the cached lines. This is a general VectorLib speed-up and
    changes no output.
  - Otherwise it builds a `TextLayout`.
- **Draw** with a layout: for each line, `lineX` comes from the align rule using the float line width (LEFT 0,
  CENTER `-w/2`, RIGHT `-w`), the same box as today. For each run:

  ```
  pose.push; translate(lineX + run.x, run.top); scale(run.scale, run.scale, 1)
  font.drawInBatch(run.glyphs, 0, 0, mute(color, run.mute), shadow, pose, buffers, mode, 0, light)
  if (run.marked) for each marked glyph: inlineRenderer.draw(ctx, node, style, localX, 0, advance,
        new Line((boxX - lineX - run.x) / s, boxWidth / s, (line.top - run.top) / s, line.height / s))
  pose.pop
  ```

  `mute(color, m)`: the RGB lerped `m` of the way toward `0x808080`, the alpha bits copied unchanged (so a `0xRRGGBB`
  caller stays vanilla-opaque and shadows stay clean). Runs with a `Style` color ignore it, as vanilla uses the style's
  RGB. The inline renderer works in the **run's own units**: icons, images, heads and blocks scale with the text around
  them, and their pose-recorded tooltip rects scale automatically.
- **Typewriter**: new `TextNode.visibleCodepoints(int n)` (`-1` = all, the default; not part of the layout key). The node
  lays out the **full** text once and draws only runs, glyphs and marked glyphs whose logical codepoint index is `< n`,
  cutting a run's glyph arrays at the boundary. Line metrics come from the full text, so "Hello " doesn't drop 7 px when
  the 2× "WORLD" starts to appear, and a heading line is tall from its first letter. `DialogPresentation` calls
  `bodyNode.text(full)` once per line and `visibleCodepoints(revealed)` per tick instead of
  `bodyNode.text(ComponentSlicer.head(...))`, which removes the per-character re-layout. Plain texts use the plain cache
  when `n` is `-1` or ≥ the length and the layout path while partially revealed. The count is in codepoints of
  `getString()` order, the same unit the typewriter already counts; `ComponentSlicer.head` stays only if another caller
  uses it, else it is deleted.
- **Hover tooltips** and hit testing use `bounds()` = `width()`/`height()` of the layout, and item tooltips come from
  the pose (above). `TextNode` has no Style hover-event tooltips today and gets none.

### NPCs_LD surfaces (stage 3)

| Surface | Sizes | How |
|---|---|---|
| Dialog body (`DialogPresentation.bodyNode`, and `bodyH` from a second TextNode) | **yes** | TextNode layout; the typewriter uses `visibleCodepoints`. The panel height already comes from `TextNode.height`. |
| Speech bubble (`NpcBubbles.canvas`) | **yes** | `text.width(font)`/`height(font)` size the bubble, with no code change |
| History log (`DialogScreen`) | **yes** | rewritten to draw cached `TextNode`s (below) |
| `StyledPreview`, ▶ `DialogPreviewScreen`, `TextEditor` plain preview | **yes** | go through the same presentation, bubble canvas or TextNode |
| Option rows, speaker (name tab), wait_for progress label | no: normal size, carriers stripped client-side; validator `Surface.LINE` warning | fixed row height and tab width from `font.width`, the same as block images |
| Chat / action bar / title (`MessageAction`) | no: sent as the `NpcMessage` payload, `{t:}` resolved and carriers stripped on the client; validator `Surface.CHAT` warning | vanilla renderer |
| NPC nameplate / entity name | no: stripped in `NpcEntity` | vanilla renderer. `NpcData` isn't a graph, so the NPC panel label says so instead of a validator warning. |
| `LangKeyPicker` secondary text | no: stripped | 13-px rows |

**History log** (`DialogScreen`, stage 3):
- Replace `historyLines` (per-frame `font.split`) with a cached list of `TextNode`s rebuilt only when
  `ClientDialogState.historyVersion()` (new counter, bumped in `pushHistory` and on clear) or the inner width changes:
  - per entry: speaker `TextNode.of(speaker.copy().withStyle(GOLD)).maxWidth(inner).color(0xFFFFFFFF).shadow(true)`
    (non-empty speakers only) and text `TextNode.of(text).maxWidth(inner).color(0xFFFFFFFF).shadow(true)`
  - a gap of `font.lineHeight + 1` after each entry, as the old blank line
- Each node's height is `height(font) + 1`. The per-entry heights and the scroll total are computed once at rebuild
  and kept with the node list (TextNode's own cache makes `height` cheap anyway), so a frame only draws the visible
  nodes. Scrolling stays pixel-based.
- Draw with `CanvasRenderContext ctx = CanvasRenderContext.hud(g)`: for visible nodes `node.at(x + 4, y)` then
  `node.render(ctx)`, then `ctx.flush()` before `disableScissor`.
- Icon tooltips now carry their node: pass `node -> inLog && historyNodes.contains(node)` instead of `node -> false`.
- `InlineIcons.drawLine` and `InlineIcons.lineHeight(Font, FormattedCharSequence, float)` lose their only caller and are
  **deleted**.

**`InlineIcons`** (stage 3):
- `glyphStyle(style, payload)` → `TextSize.withPayload(style.withBold(false).withFont(FONT), payload)`, so a glyph in a
  sized run keeps its size.
- Every `insertion.startsWith(...)`, the `ICONS`/`IMAGES`/`BLOCKS` cache keys and `block()`/`icon()` parsing operate on
  `TextSize.payload(insertion)`.
- `wrapWidth(node)` used for `lineHeight` and block drawing becomes `wrapWidth(node) / TextNode.runScale(style)`: the
  renderer works in run units, so a `fit` block still spans the wrap width.
- Blocks inside a sized run scale with it: sizes are "in the text's own pixels", as README already says for the text
  scale. A block's advance is clamped to `wrapWidth(node) / runScale(style)` run units, so an explicit `64x64` block in a
  2× run on a 100-px bubble still fits the wrap width (the layout's width cap is only the safety net).

**Registration**: new `client/dialog/TextSizes.java` with `register()` called next to `InlineIcons.register()` in
`NpcsLdClient`:

```java
TextNode.runStyler(new TextNode.RunStyler() {
    public float scale(Style s)   { return TextSize.of(s).map(TextSize.Size::scale).orElse(1f); }
    public float mute(Style s)    { return TextSize.of(s).filter(TextSize.Size::muted).isPresent() ? 0.4f : 0f; }
});
```

---

## D. Serializer `Component → Optional<String>`

`MarkdownText.serialize(Component c)`:

1. **Expressible check** (walk the tree). Every node's contents must be `PlainTextContents`. The style must have no
   click event, no hover event, a font that is null or `Style.DEFAULT_FONT`, and an insertion that is null or a
   **payload-free** `TextSize` carrier. A foreign insertion, set on the node or inherited, is inexpressible. Anything
   else → `Optional.empty()`.
2. **Flatten** with `c.visit((style, str) -> …, Style.EMPTY)` into per-codepoint attributes: `B I U S O` =
   `style.isBold()`… (true = on; `false` and unset are both "off", so an explicit `false` under no styled parent is
   expressible), `color` = `getColor().getValue()` or none (named colors such as `gold` are just their RGB), and `size`
   = `TextSize.of(style)` or none. The attributes of `\n` are ignored. A `{` also records `brk` = it is the last
   codepoint of its `visit` segment and another segment follows (how A step 5 represents an escaped `{`).
3. **Lines** (split at `\n`). A line's heading is the common heading of **all** its chars. A heading on only some chars
   of a line, or differing headings on one line → `Optional.empty()`. An empty line has no heading.
4. **Emit per line.** If the line has a heading, write its marker and one space. Walk the chars.
   - **Spans**: a size span is always outside a color span.
     - When the char's size value (the carrier value, not the heading) differs from the open one: close the color span
       if open, close the size span if open, open the size span if the new value is non-null, then open the color span
       if the char has one.
     - When only the color differs: close and reopen the color span.
     - Close all spans (color, then size) at line end. Spans are reopened after the next line's heading marker, so a
       heading marker is always at the true line start.
     - Colors are written `{#rrggbb}` in lowercase hex; sizes `{size:<canonical value>}`.
   - **Emphasis**:
     - For each flag, take its maximal intervals within the line. Each interval's first and last char must be
       non-whitespace, else `Optional.empty()`.
     - At one position, openers are ordered by interval end descending, ties in the order `B, I, U, S, O`. So `**` then
       `*` gives `***`.
     - Closers follow a stack (reverse of opening). An interval that must close while a later-opened flag is still open
       closes that flag first and reopens it right after.
     - Markers: `**`, `*`, `__`, `~~`, `||`.
   - **Order at one boundary**: emphasis closers, then span closers, then span openers, then emphasis openers.
5. **Escape literal text** (a pass over the token sequence of literal chars and emitted markers):
   - Inside a stretch of literal chars that matches the opaque placeholder pattern from A, **escape nothing**, except:
     - if a marker or span boundary falls strictly inside the stretch, write its opening `{` as `\{` (an escaped `{`
       never starts a token) and emit the markers and escapes inside normally: `parse("{**player**}")` →
       `"\{**player**}"`;
     - if its opening `{` has `brk`, write `\{`: `parse("\{player}")` → `"\{player}"`.
     A `{` with `brk` that doesn't start such a stretch is written as the other rules say (the boundary changes nothing).
   - `\` → `\\` always. `*` → `\*` always (a lone `*` can still pair).
   - `_`, `~`, `|` → escaped when the previous or next character of the final output (literal or marker) is the same
     character (`x_x` stays, `a__b` becomes `a\_\_b`).
   - `{` → `\{` when the output from there matches the color, size or `{/}` token.
   - At a true line start (before any heading marker is added, i.e. literal content of a line without a heading): a line
     beginning `#`, `##` or `###` then a space → `\#…`; `-#` then a space → `-\#…`.
6. **Verify**: `sameRendering(parse(out), c)` compares the per-codepoint `(char, B, I, U, S, O, rgb | none, size | none)`
   lists, ignoring `\n` attributes; `size` compares heading and canonical value. For a `{` whose text from there matches
   the opaque placeholder pattern, `brk` is compared too: that node boundary decides whether a placeholder pass fills it.
   On any difference return
   `Optional.empty()`. The encoder then writes JSON, so a serializer bug can cost a pretty string but never change
   content. This costs one parse per encode (save and export), never per frame.

### Canonical form (what the editor and exports write)

- Colors are lowercase `{#rrggbb}`, named colors included.
- Spans don't cross newlines. Size is outside color. Headings use `# `, `## `, `### `, `-# `.
- Emphasis markers in the order above. Adjacent equal runs are merged by construction (attributes per char).
- Escapes only where step 5 says. `{size:}` values are canonical (`1.50` → `1.5`, `2.0` → `2`).
- Example: `serialize(parse("{#FF8800}**Bram** here\nand {#FF8800}there{/}"))` =
  `"{#ff8800}**Bram** here{/}\nand {#ff8800}there{/}"`. The unclosed first span stays literal only if there is no `{/}`
  later. Here a later `{/}` closes it across the newline, so canonical closes and reopens per line.

### Test invariants (`MarkdownTextTest`)

1. For every A.2 input `s`: `sameRendering(parse(serialize(parse(s)).orElseThrow()), parse(s))`.
2. `serialize(parse(s)) == canonical(s)`, given as an explicit expected-string table (a few rows per A.2 group, plus
   escapes: `"5*3"` → `"5\*3"`, `"a__b"` → `"a\_\_b"`, `"x_x"` → `"x_x"`, `"# not"` as literal → `"\# not"`,
   `"-# x"` literal → `"-\# x"`, literal `"{#ff0000}"` → `"\{#ff0000}"`, literal `"{/}"` → `"\{/}"`,
   `"{item:a__b}"` → unchanged, `"C:\dir"` → `"C:\\dir"`, `"\{player}"` → `"\{player}"`, `"{**player**}"` →
   `"\{**player**}"`).
3. Idempotence: `serialize(parse(x)) == x` for every `x = serialize(parse(s))`.
4. Empty for: `translatable`, `keybind`, a click event, a hover event, a non-default font, a foreign insertion, a heading
   on part of a line, bold on a leading space (`{"text":" a","bold":true}`).
5. Fuzz: 10 000 strings from a fixed seed over the alphabet
   `a ␠ * _ ~ | \ { } # - \n {#ff0000} {/} {size:2} {player} Я`, length ≤ 40. `parse` never throws, and (1) and (3)
   hold whenever `serialize` is present. It must be present for every `parse` result built from plain literals (the
   flanking rule of A step 4 and the `\{` rules of step 5 are what make this hold for span tokens and brace text).
6. `escape(s)` is present for every string, and `parse(escape(s)).getString().equals(s)` (fuzz).

---

## E. Codec

A single shared codec, `MarkdownText.CODEC`, exposed as `Codecs.TEXT`:

```java
decode(ops, input):
    DataResult<String> s = ops.getStringValue(input);
    if (s.result().isPresent()) return success(Pair.of(parse(s), ops.empty()));
    return ComponentSerialization.CODEC.decode(ops, input);   // objects and arrays: vanilla, with its clean errors
encode(c, ops, prefix):
    Optional<String> md = serialize(c);
    if (md.isPresent()) return success(ops.createString(md.get()));
    DataResult<T> v = ComponentSerialization.CODEC.encode(c, ops, prefix);
    // Never let a fallback be a bare string (it would decode as Markdown): wrap it as {"text": s}.
    return v.map(t -> ops.getStringValue(t).result().map(str -> ops.createMap(Map.of(ops.createString("text"), ops.createString(str)))).orElse(t));
```

- **Fields switched**: `DialogNode.text`, `DialogNode.speaker` (`optionalFieldOf`), `OptionNode.text`, `BubbleNode.text`,
  `MessageAction.text`, `NpcData.name` (`optionalFieldOf("name", Component.literal("NPC"))`; `parse("NPC")` equals the
  default, so it is still omitted). `fieldOf` keys don't change, so `FormatDocTest` keeps passing.
- **`progress_label`** stays `Codec.STRING` holding Markdown. `WaitForNode` gains a memoized `progressLabelText()`
  (lazy `volatile Component`).
- **Ops**:
  - JsonOps and RegistryOps (datapacks, editor payloads, presets): strings.
  - **NbtOps** (`NpcEntity` sync and save): a `StringTag` when expressible, else the vanilla compound. The client
    decodes the synced tag once per change (`cachedTag`).
  - Network views stay `ComponentSerialization.STREAM_CODEC` (resolved text with carriers in insertion).
- A string never fails to decode. Only malformed objects fail, with vanilla's `DataResult` error.
- **Only a field whose whole value is a string is Markdown.** Inside a JSON component object or array (`extra`, `with`,
  `["**a**", "b"]`) strings are plain literals, because the vanilla codec decodes them. FORMAT.md says so ("inside a
  JSON component object, strings are plain text").

**Round-trip tests** (`common/src/test/java/net/ledok/npcsld/dialog/MarkdownCodecTest.java`):
1. A dialog JSON containing Markdown strings covering every A.2 group, a heading plus a size span, a newline, a JSON
   object `translatable` with `with` arguments, an object with a `clickEvent`, an object `{"text":"**x**"}` (a literal
   whose canonical form is `"\*\*x\*\*"`), an array `["**a**", "b"]` (plain literals, canonical `"\*\*a\*\*b"`), and
   `"\{player}"`.
   Steps: decode, encode to a string (compare with a checked-in expected string), decode that, encode again → **byte
   identical**; `DialogGraph` equality between the first and second decode.
2. `NpcData` through `NbtOps` (Markdown name → `StringTag`; a `translatable` name → compound) round trips equal.
3. `ComponentSerialization.STREAM_CODEC` with a `RegistryFriendlyByteBuf` keeps the carrier insertion of a parsed
   heading.
4. `Codecs.TEXT` decodes a JSON number as a clean error, not an exception.
5. The existing `DialogGraphCodecTest`, `NpcPresetCodecTest`, `WaitForNodeCodecTest` and `ExampleFilesTest` stay green.

---

## F. Call sites

Stage numbers are from [J](#j-work-split). File paths are relative to `common/src/main/java/net/ledok/npcsld/` unless
they say otherwise.

### Stage 1: core

- **`util/LegacyText.java`** and **`common/src/test/java/net/ledok/npcsld/util/LegacyTextTest.java`**: delete.
- **`util/MarkdownText.java`** (new; A, D, E, problems) and **`util/TextSize.java`** (new; B).
- **`util/Codecs.java`**: `public static final Codec<Component> TEXT = MarkdownText.CODEC;`.
- **`dialog/node/DialogNode.java`, `OptionNode.java`, `BubbleNode.java`, `dialog/action/MessageAction.java`,
  `npc/NpcData.java`**: `ComponentSerialization.CODEC` → `Codecs.TEXT`, and drop the now-unused import.
- **`dialog/node/WaitForNode.java`**: `progressLabelText()` memo. Javadoc: the label is Markdown.
- **`dialog/runtime/DialogSession.java:532-537`**: `Placeholders.apply(w.source().progressLabelText(), player, npc)`.
- **`util/Placeholders.java`**:
  - `apply(String)`: the `{t:}` value is npc_lang → `Language.getInstance().getOrDefault` → `MarkdownText.plain(value)`,
    then `applyPlain`. Javadoc: "formatting is stripped".
  - The lang function becomes `Function<String, Optional<Component>>` (already parsed).
    `apply(Component, player, npc)` passes `key -> ServerLang.get().lookupText(player, key)`, and `preview(...)` takes the
    same type (callers pass `LangKeys::serverText`).
  - `withLangKeys`: a known value → `TextSize.splice(fillPlain(parsedValue, s -> applyPlain(s, …)), style)`, a copy whose
    literal runs have the plain placeholders filled (per literal node, so an escaped `{` node is never joined), styles
    kept, carriers merged (B), and no nested `{t:}`. **Parsing comes before filling**, so a player named `__Mr__Cool`
    can't inject underline. An unknown key → `langMarker(key)` =
    `Component.translatableWithFallback(key, "{t:" + key + "}")`. Vanilla draws the translation, or `{t:key}` as
    written when no side knows the key (the same way an unknown `{key:}` stays visible). That exact fallback marks a
    `{t:}` origin for the client; no other sender produces it.
  - No `applyForChat`: messages use `apply(Component, …)` like every other text, unknown keys stay markers, and the
    client resolves them in its own language (below). Keys shipped in a mod jar's lang file are known to the client
    too, so a Ukrainian player gets Ukrainian where the server `Language` would have answered in English.
  - A package-private overload of the fill step taking a `UnaryOperator<String>` for tests (no `Player` needed).
- **`dialog/ServerLang.java`**: new `Optional<Component> lookupText(ServerPlayer, String key)`, which is `lookup` plus a
  `ConcurrentHashMap<String, Component>` parse cache keyed by the value string and cleared in `apply(...)` and
  `reloadLocal()`. Javadoc: "Values are Markdown (see `MarkdownText`)".
- **`dialog/action/MessageAction.java`**: `resolved = ItemPlaceholders.toChat(Placeholders.apply(text, ctx.player(), ctx.npc()))`,
  then `DialogNetwork.sendToPlayer(player, new DialogPayloads.NpcMessage(resolved, kind))` for all three kinds (drop the
  `ClientboundSetTitleTextPacket`, `displayClientMessage` and `sendSystemMessage` calls and their imports).
- **`network/DialogPayloads.java`**: new `record NpcMessage(Component text, MessageAction.Kind kind)` (or a byte
  ordinal) with `ComponentSerialization.STREAM_CODEC`, registered like `NpcBubble` in
  `fabric/.../NpcsLdFabric.java` (`playS2C`) and `neoforge/.../NpcsLdNeoForge.java` (`playToClient`).
- **`npc/NpcEntity.java`**:
  - `setData`: `setCustomName(TextSize.strip(data.name()))`.
  - `getName()` returns a stripped name cached with `cached` (compute where `cached` is assigned in `data()`/`setData`;
    never per call). The dialog speaker default (`getDisplayName` → `getName`) is then stripped too.
- **`NpcCommands.java:64-69`**: `spawn <name…>` → `MarkdownText.parse(name)`. `set <npc> name` switches from
  `ComponentArgument` to `StringArgumentType.greedyString()` parsed as Markdown. JSON-object names go through preset
  files and the editor.
- **`util/PlaceholderArgs.java`**: `Surface.sizeProblem()` returns null for `BLOCKS`. `LINE`: "headings, subtext and
  {size:} only apply in dialog lines and speech bubbles — here the text is drawn at normal size and color". `CHAT`:
  "headings, subtext and {size:} have no effect in chat, action bar and title messages — the text is drawn at normal
  size and color".
- **`dialog/GraphValidator.java`**:
  - `textProblems` adds `MarkdownText.problems(text, surface)`.
  - `:150` uses `w.progressLabelText()` (no `LegacyText`).
  - `MarkdownText.problems` reports each distinct message once and never throws:
    - a literal run containing a valid `{#rrggbb}` or `{size:v}` token → "`{#ff8800}`: this color span is never closed
      with {/} — it shows as written" (size: "this size span…"). Escaped literals trigger it too; a literal brace span is
      nonsense to show players, so that false positive is accepted.
    - `\{#[^}\s]*\}` that isn't valid → "`{#ff88}`: a color needs 6 hex digits, like {#ff8800} — it shows as written"
    - `\{size:[^}]*\}` that isn't a SIZE_OPEN token → "`{size:big}`: a size is a plain number from 0.5 to 4, like
      {size:1.5} — it shows as written" (a well-formed number outside the range is a SIZE_OPEN and gets the range
      message below instead)
    - a literal `{/}` → "a {/} closes nothing (no {#color} or {size:} span is open) — it shows as written"
    - a carrier value outside [0.5, 4] → "`{size:9}`: sizes go from 0.5 to 4 — it is drawn at 4" (or "at 0.5")
    - any carrier where `surface.sizeProblem() != null` → that message
    - **Unclosed Markdown markers are not reported.** A literal `*`/`**` is normal text ("5*", "rated 4**"), it can't be
      told apart from an escaped one, and it is visible in the preview.
- **`client/watch/ClientKeyText.java`**: `apply(text, blocks, light)` =
  `InlineIcons.apply(keys(blocks ? resolved : TextSize.strip(resolved)), blocks, light)` with
  `resolved = ClientLangText.resolve(text)`. One-line surfaces lose carriers **before** icons are made. Javadoc updated.
- **`client/dialog/ClientLangText.java`** (new, client):
  - `resolve(Component)` walks the tree. Fast path: no `TranslatableContents` whose `getFallback()` equals
    `"{t:" + getKey() + "}"` with no args → the same instance.
  - Each marker becomes `Component.empty().withStyle(marker.getStyle())` holding
    `TextSize.splice(parsed client translation, effective parent style)` (`Language.getInstance().has(key)` →
    `MarkdownText.parse(getOrDefault(key))`, else the literal `{t:key}`), followed by the marker's resolved siblings.
    The parsed runs inherit the surrounding style through `applyTo`: unset flags inherit, their own color and flags
    win, and carriers merge (B).
  - Parse cache `Map<String, Component>` keyed by key, dropped when `Language.getInstance()` is a different instance.
    Plain placeholders inside client translations can't be server-filled (unchanged, documented).
  - Vanilla translatables (item names, `npcs_ld.dialog.continue`) have no `{t:…}` fallback and are never touched.
- **Messages on the client** (no global chat hooks, no mixins): new `client/dialog/ClientMessages.java`,
  `show(DialogPayloads.NpcMessage p)`: `c = TextSize.strip(ClientLangText.resolve(p.text()))`, then CHAT →
  `mc.getChatListener().handleSystemMessage(c, false)`, ACTIONBAR → `handleSystemMessage(c, true)` (both keep vanilla's
  chat-visibility option, narration and other mods' system-message hooks), TITLE → `mc.gui.setTitle(c)` (what vanilla's
  title packet handler does). Receivers: `fabric/.../client/NpcsLdFabricClient.java`
  (`ClientPlayNetworking.registerGlobalReceiver`, run on the client thread like `NpcBubble`) and
  `neoforge/.../client/NeoForgeClientPayloads.java`. Titles therefore get the full `{t:}` treatment, client resource
  packs included.
- **Editor (mechanical, so it compiles)**:
  - `TextEditor.java`: source = `MarkdownText.serialize(initial).orElseGet(() -> MarkdownText.escape(initial.getString()))`.
    Every `LegacyText.toComponent(x)` → `MarkdownText.parse(x)`. `preview(...)`: `Placeholders.preview(text, player, npc,
    LangKeys::serverText)`, and for `Scope.MESSAGE`
    `TextSize.strip(ItemPlaceholders.toChat(ClientLangText.resolve(...)))`. The toolbar is left for stage 3.
  - `Inspector.java`:
    - `component()` shows `serialize` in a single-line Markdown field with ✎ and extract, and keeps the JSON branch.
      Javadoc: Markdown.
    - `extractButton`: `raw = serialize(value).orElseGet(() -> escape(value.getString())).trim()`, sent as **one** key
      with the whole Markdown line (headings and newlines included). The `{t:…}` check stays.
    - Speaker field: built with `component()` like the other text fields (a Markdown single-line field, or the JSON
      branch when `serialize` is empty), so a translatable speaker from a JSON file is never baked to English by
      `getString()`. Blank Markdown = `Optional.empty()` (NPC name).
    - Progress label hint: "progress label (Markdown, e.g. 'Zombies slain'; blank = numbers only)".
    - `legacyComponentField` → rename to `markdownComponentField` with `parse`/`serialize`, or delete it if nothing calls
      it.
  - `Forms.java:320-321`, `FormFields.java:88-95`: `serialize(...).orElseGet(escape(getString()))` and `parse`.
  - `NpcPanel.java:139-143`: label "name (Markdown · sizes don't apply to names · Enter applies)", `serialize`/`parse`.
  - `LangKeyPicker.java:43-44`: server texts → `LangKeys.flatText(e)`, comment "Server texts are Markdown". Client texts
    stay literal (newlines replaced by spaces): unknown whether `{t:}` uses them, and item names must not be parsed.
  - `LangKeys.java`: `entry` keeps the **raw** value in `Entry.text` (the lower-case `search` string stays flattened);
    check every `Entry.text()` caller. `Optional<Component> serverText(key)` parses the raw value, with a parse cache
    cleared in `onTable` (last chunk) and `clear()`. `flatText(entry)` (cached with it) = `TextSize.strip` of the parsed
    value with `\n` replaced by a space inside its literal runs, so "Title\n# Sub" shows as "Title Sub" with the heading
    parsed instead of a literal `# `.
  - `StyledPreview.java:133`: `LangKeys::serverText`.
- **Bundled and example JSON** converted to Markdown strings:
  - `data/npcs_ld/npc_dialogs/example_farmer.json`: gold → `{#ffaa00}…{/}`, italic → `*Curse those carrot thieves...*`,
    green → `{#55ff55}{t:…}{/}`
  - `placeholder.json`: gray → `{#aaaaaa}…{/}`
  - `docs/examples/compat/.../npc_dialogs/mentor.json`: plain objects → strings
  - `npc_presets/mentor.json`: name → `{#ff55ff}Mentor{/}`
  - `docs/examples/datapack/.../guide.json` and `npc_presets/guide.json`, `docs/example-presets/farmer_bram.json`: the
    same where expressible

  Keep `ExampleFilesTest` assertions green (adjust only `getString()` expectations if a test compares them).
- **Tests**:
  - `util/MarkdownTextTest` (A.2 and D invariants plus fuzz)
  - `dialog/MarkdownCodecTest` (E)
  - `dialog/MarkdownProblemsTest` (each validator message, each surface; a bundled-style text has none)
  - `util/TextSizeTest` (format, `strip` is structural: a `translatable` next to a sized literal keeps its
    `TranslatableContents`, payloads kept, same instance without carriers; `merge`/`splice`; cache, clamp and
    out-of-range, canonical values)
  - `dialog/PlaceholdersLangTest` (a Markdown `{t:}` value spliced into a bold run inherits; `-# {t:x}` with a
    `{size:2}` value keeps muting (`sub|2`); a player name with `__` isn't parsed; `\{player}` in a line and in a lang
    value stays literal `{player}`; an unknown key yields the `{t:key}` marker; `apply(String)` strips formatting)
  - `client/dialog/ClientLangTextTest` (`Language.inject` a test language: the marker resolves as Markdown, a vanilla
    translatable, `translatableWithFallback(k, k)` and `translatableWithFallback(k, "other")` stay untouched, a missing
    key shows `{t:key}`, carriers merge)
  - `bootstrap()` like the existing tests

### Stage 3: rendering and editor

- `client/dialog/TextSizes.java` (new) plus the call in `client/NpcsLdClient.java`.
- `client/dialog/InlineIcons.java`: C changes; `drawLine` and `lineHeight(Font, …)` deleted.
- `client/DialogScreen.java`: the history log rewrite (C).
- `client/ClientDialogState.java`: `historyVersion()`.
- `client/editor/TextEditor.java`: G.
- `client/editor/MarkdownEditing.java` (new, pure) with `common/src/test/java/net/ledok/npcsld/client/editor/MarkdownEditingTest.java`.
- `client/dialog/DialogPresentation.java`: the typewriter sets the full text once and `visibleCodepoints` per tick (C).
- `client/npc/NpcBubbles.java`: expected to need no change. Verify in the preview with `# Big`, `-# small`, `# Їжак`
  under a normal line, `Hello {size:2}WORLD{/}` through the typewriter, and `{size:1.5}{item:minecraft:diamond}{/}`.

---

## G. Editor UX (`TextEditor`, stage 3)

The toolbar (left to right, 18×16 tools, labels as styled `Component`s instead of `§` strings) is `B` (bold style),
`I`, `U`, `S`, `▒` (obfuscated), a gap, **color** (a 22×16 button showing a small square of the last picked color),
**size** (`Aa ▾`, only when `scope == Scope.DIALOG`: dialog text and bubbles), a gap, `{PH}` (unchanged).

**Removed** from `TextEditor`: the 16 `Swatch` buttons and the `Swatch` class, the `&r` tool, `apply(TextArea, String)`,
`activeCodes`, the `&` hints, the `ChatFormatting` import if unused, and javadoc mentioning `&` codes.

All edit logic lives in `client/editor/MarkdownEditing` as pure functions returning `record Edit(String text, int
selStart, int selEnd)`, applied with `area.text(...)` then `area.select(...)` (existing `TextArea` API) and
`onChange`. `MarkdownEditingTest` covers each rule below.

- **`toggle(text, s, e, Marker m)`** for B/I/U/S/O:
  1. If the selection spans newlines, apply per line to each non-blank line part (markers can't cross lines).
  2. Trim the selection of whitespace on both ends; markers must touch.
  3. Empty selection: if the caret sits between `mm` (e.g. `**|**`), remove both; else insert `mm` and put the caret in
     the middle.
  4. **Read the state from the parser, never by counting adjacent chars.** `MarkdownText.emphasis(line)` gives every
     matched interval with its consumed marker ranges. The flag is **on** at the selection when one interval of that
     flag covers every non-space char of the (trimmed) selection.
     - **On → remove it from the selection only.** Take the covering interval; delete the marker chars consumed for
       this flag (for a `***` run only its share: toggling bold on `***a***` gives `*a*`); then re-wrap the parts of the
       interval left and right of the selection that are non-blank, trimmed so the markers touch. `**hello world**` with
       `world` selected → `**hello** world`; `hello` selected → `hello **world**`.
     - **Off, or on for only part → add.** First remove the flag from partial intervals inside the selection (as
       above), then wrap `m + sel + m`. Where the new marker would touch a marker of the same char belonging to an
       interval of the same flag (`**a**` + bold on the following `b`), merge the two intervals instead (drop the
       touching closer and opener: `**ab**`), so no over-long, literal `****` run is ever produced.
     - **Check every result.** After any edit, `MarkdownText.parse` of the edited line must give exactly the intended
       per-char flags (the old flags with this flag set or cleared on the selection). If it doesn't (for example new
       markers touching a same-char marker of another flag, `*a*` + bold on the next word), the tool builds the intended
       styled line and writes `MarkdownText.serialize` of it in place of the line. The canonical serializer always
       produces valid nesting, and the selection is mapped by counting content chars.
  5. `__`/`~~`/`||` use the same rule (single-kind flags).
  6. The selection stays on the inner text. `MarkdownEditingTest` covers: on/off for each marker, the `**hello world**`
     split both ways, a `***` share, merging with a neighbouring interval, a partially bold selection, and a line whose
     result is re-checked against `MarkdownText.emphasis`.
- **Color** → `ColorPicker.open(canvas, x, y, button, initial)`:
  - `.presets(the 16 ChatFormatting colors in enum order)`, `.onClear(...)`, `.onPick(rgb -> …)`, focus back to the
    area on close.
  - The initial color is the enclosing span's when the selection is exactly wrapped by `{#hex}`…`{/}` (the selection or
    the text right outside it), else the last picked.
  - Pick: `MarkdownEditing.color(text, s, e, rgb)`:
    - already wrapped → replace the hex
    - empty selection → insert `{#rrggbb}{/}` with the caret between
    - else wrap `{#rrggbb}` + sel + `{/}`
    - no whitespace trimming (spans don't need touching)
    - a selection starting at a line start in front of a heading marker starts after the marker
  - **None** (`onClear`) unwraps an exactly wrapped selection and otherwise does nothing.
- **Size menu** (`ContextMenu` under the button):
  - `Heading 1   #`, `Heading 2   ##`, `Heading 3   ###`, `Subtext   -#`, `Normal text`, `Size…`, plus `Remove size` when
    the selection is exactly wrapped by `{size:v}`…`{/}`.
  - Heading items call `MarkdownEditing.heading(text, s, e, kind)`. For every line touched by the selection (or the caret
    line), strip `^(#{1,3}|-#) `. If all touched lines already had `kind`, leave them stripped (toggle off); else
    prefix `kind.marker() + " "`. `Normal text` only strips. The selection shifts with the edits.
  - `Size…` opens a small popup: a VectorLib `Slider(120, 0.5, 4, 0.25, initial, …)` (it takes `double` steps;
    `NumberField` is whole numbers only), a `TextNode` showing the value as `×1.5`, plus Apply and Cancel. The initial
    value is the enclosing span's when wrapped, else 1.5. Apply → `MarkdownEditing.size(text, s, e, value)` with the
    canonical value, which wraps like color (replaces the value when already wrapped, inserts `{size:v}{/}` when empty).
- **Hints**
  - with placeholders: "Markdown: \*\*bold\*\* \*italic\* \_\_underline\_\_ \~\~strike\~\~ \|\|obfuscated\|\| ·
    {#ff8800}color{/} · # heading · {size:1.5}size{/} · \\* for a literal \* · {PH} inserts placeholders · Enter = new
    line"
  - without a size menu (options, messages, names): drop the heading and size parts
  - without a scope: drop `{PH}`
- **Preview**: unchanged (`StyledPreview` for dialog, option and bubble; the plain preview otherwise). Sizes show once
  the stage 3 styler is registered.
- **Inspector** single-line fields show Markdown (stage 1). No keyboard shortcuts for the tools (not requested).

---

## H. VectorLib

### H1. `ColorPicker`

`net.ledok.vectorlib.client.canvas.widget.ColorPicker extends Widget implements VectorCanvas.PopupListener`. It follows
the conventions of `ContextMenu`, `Dropdown` and `Modal`: it rebuilds children in `rebuild()` (`refresh()` on state
change, never per frame), follows `canvas().theme().widgets()` unless `style(...)` pins one, uses single-consumer hooks
(setters replace), and is pushed with `canvas.pushPopup(owner, picker)` so it stacks over dialog popups.

```java
public ColorPicker(int initialRgb);                               // 0xRRGGBB
public static ColorPicker open(VectorCanvas canvas, float rootX, float rootY, @Nullable CanvasNode owner, int initialRgb);
                                                                  // clamps inside the canvas like ContextMenu, pushes the popup,
                                                                  // focuses the hex field, returns the picker for chaining
public ColorPicker presets(List<Integer> rgb);                    // any length; rows of 16 swatches
public ColorPicker onChange(@Nullable IntConsumer live);          // every edit: SV/hue drag, valid hex typed, swatch click
public ColorPicker onPick(@Nullable IntConsumer pick);            // Apply button or Enter
public ColorPicker onCancel(@Nullable Runnable cancel);           // Cancel, Esc, click outside, replaced by another popup
public ColorPicker onClear(@Nullable Runnable clear);             // when set, a "None" button appears (reset to default)
public int color(); public ColorPicker color(int rgb);
public static List<Integer> recent();                             // most recent first, shared by all pickers, in memory only
static void remember(int rgb);                                    // dedupe, move to front, cap 16
static void clearRecent();                                        // package-private, for tests (@BeforeEach)
```

- **Layout** (about 196×150, padding 6):
  - SV square 110×110 at (6,6), hue bar 12×110 at (122,6)
  - right column at x 140, 50 wide: a new/old preview pair 50×14 each (clicking old reverts), the hex `TextField`
    50×16, Apply, Cancel, and None when `onClear` is set
  - below: preset rows (10×10 swatches, 1 gap, 16 per row), then one row of recent colors (as many as fit, hidden when
    empty)
  - the background is `style.popup().create(0, 0, w, h)`; the swatch hover ring and the selected ring use `style.accent()`
- **Drawing**:
  - SV = `Shapes.rect(...).fill(Paint.linearGradient(x0,0,x1,0, WHITE, hueRgb))` plus an overlay rect
    `linearGradient(0,y0,0,y1, 0x00000000, BLACK)`
  - hue = 6 stacked rects, each a vertical `linearGradient` between consecutive stops (red, yellow, green, cyan, blue,
    magenta, red)

  That is 8 quads with vertex colors via `Tessellator.fill`. Axis-aligned linear gradients interpolate exactly across
  the two triangles. Markers are a 1-px ring (`Shapes.circle` stroke) and a hue line. No texture, no per-frame work.
- **State**: `h ∈ [0,360)`, `s, v ∈ [0,1]` are kept in HSV, so dragging to grey or black doesn't lose the hue. The RGB
  is derived from them. `color(rgb)` recomputes HSV and keeps the old hue when `s == 0 || v == 0`.
- **Input**: mouse down in SV or hue captures and drag updates (`onMouseDrag`, like `Slider`). Swatch click → `color(rgb)`
  plus `onChange`.
- **Hex field**: accepts `#rrggbb`, `rrggbb`, `#rgb` or `rgb`, case-insensitive and trimmed. Valid input → live
  `color` + `onChange`. Invalid input keeps the last valid color and shows it with `textDisabled`. It shows lowercase
  `#rrggbb` after drags.
- **Keys**: Enter (hex field `onSubmit`, or the picker focused) = Apply. Esc: the canvas closes the top popup →
  `popupClosed()` → `onCancel` unless applied. With the hex field focused, the first Esc blurs it (`TextField.consumesEsc`,
  as elsewhere).
- **Apply**: `remember(rgb)`, set `applied`, `onPick.accept(rgb)`, `canvas.closeTopPopup()`.
- **Color math** in `Colors` (general, next to `lerp`): `int hsvToRgb(float h, float s, float v)`,
  `float[] rgbToHsv(int rgb)`, `OptionalInt parseHex(String)`, `String toHex(int rgb)` (lowercase, `#`).
- **Gallery**: `WidgetDemoScreen` gets a `Button "Color…"` opening the picker with the 16 vanilla colors as presets,
  with the status line showing `color = #rrggbb` on change, pick and cancel. Grow the canvas height if needed.
- **Headless tests**:
  - `ColorsTest`: HSV↔RGB round trips for the 16 vanilla colors and the primaries; the hue of a grey is 0; `parseHex`
    accept and reject table; `toHex`.
  - `ColorPickerTest` (calls `clearRecent()` in `@BeforeEach`, so cases don't depend on each other): `remember` order,
    dedupe and cap of 16; `color(rgb)` keeps the hue for black; hex input updates
    `color()` and fires `onChange`; Apply fires `onPick` and not `onCancel`; `closeTopPopup` without Apply fires
    `onCancel` (a headless `VectorCanvas` like `ModalTest`).

### H2. Sized and muted text runs in `TextNode`

```java
/**
 * Per-run look for text: a scale relative to the node's text and a color mute, decided by the glyph's Style. For sized
 * headings, inline size spans, muted subtext. Single consumer, like inlineRenderer. Called while laying out (once per
 * text, wrap width, scale, language or font-option change), never per frame; keep it cheap.
 */
public interface RunStyler {
    float scale(Style style);                           // > 0; 1 = normal
    /** 0..1: how far the node color's RGB is blended toward mid-grey 0x808080 for this run. The alpha is untouched,
     *  so shadows stay clean. Runs with a Style color are drawn in that color and don't change. */
    default float mute(Style style) { return 0; }
}
public static void runStyler(@Nullable RunStyler styler);
public static float runScale(Style style);              // 1 without a styler; clamped to [0.05, 16]
public TextNode visibleCodepoints(int n);               // -1 = all (default); draws only the first n codepoints, layout from the full text
```

- **Semantics** (C): baselines align, a line is as tall as its tallest run (and marked glyph × run scale), wrapping uses
  scaled widths through vanilla's `StringSplitter`, alignment uses the line's float width, and ellipsis uses
  `headByWidth` on the scaled splitter. Marked inline glyphs in a scaled run are drawn under the run's scaled pose with
  run-local `x`, `y`, `advance` and `Line`, and their `lineHeight` is multiplied by the run scale. Update the
  `InlineRenderer` javadoc to say so.
- **Paths**:
  - texts whose runs are all `scale 1, mute 0` (always, without a styler) → today's output, but the `font.split` lines,
    heights and width are cached instead of recomputed in every `height`/`width`/`draw` call (a general speed-up; the
    NPCs_LD history log draws up to 200 nodes per frame)
  - texts with styled runs, or a partial `visibleCodepoints`, build and cache a `TextLayout`
- **Cache invalidation**: `text(...)`, `maxWidth`, `scale`, `ellipsis` (setters already exist and call
  `markNeedsLayout`), a different `Language.getInstance()`, a different `runStyler` instance, or changed
  `forceUnicodeFont` / `japaneseGlyphVariants` options. `lineSpacing` and `visibleCodepoints` aren't in the cache; they
  are applied at measure and draw.
- **Metrics details from C**: the `ACCENT` reserve above sized lines, and `width` capped at the wrap budget.
- **Tests** (`TextLayoutTest`, headless, fake `WidthProvider` of 6 per char, identity-ish visual order via
  `FormattedText.visit` into codepoints, a styler reading an insertion `"x2"`/`"half"`):
  - wrapping counts scaled widths (a 2× word breaks earlier)
  - unscaled text breaks exactly like `new StringSplitter(base).splitLines`
  - line heights 9 / 21 (18 + the 3-px accent reserve) and baseline tops (a 1× run in a 2× line sits 10 px lower)
  - a 2× line after a 1× line: an accent-height glyph (10 px above the baseline, ×2) reaches no more than 3 px above
    its own line top, i.e. it stays below the previous line
  - width = the widest line, capped at the budget; a 2× block glyph wider than the budget reports the budget
  - a `tall` marked glyph line reports the budget width
  - empty lines and `\n`
  - ellipsis cuts by scaled width
  - mute passes through and splits runs
  - `budget 0` stays one line
  - partial reveal: line metrics of `"Hello " + 2× "WORLD"` are identical for every visible count, and runs are cut at
    the count
  - the plain cache: a font-option or language key change rebuilds, an unchanged key doesn't
  - Call `SharedConstants.tryDetectVersion(); Bootstrap.bootStrap();` in `@BeforeAll` if `Style` needs it.
- **CHANGELOG** (`# 0.2.3`):
  - **`TextNode.runStyler(RunStyler)`** — runs of text at their own scale and color mute: layout, measuring, wrapping,
    baseline alignment, taller lines (with room for accented capitals), inline renderer units
  - **`TextNode.visibleCodepoints(int)`** — typewriter reveal without re-layout or line jumps
  - **`TextNode` measure cache** — lines, heights and width cached per text, width, scale, language and font options
    instead of re-split on every call
  - **`ColorPicker`**
  - **`Colors.hsvToRgb` / `rgbToHsv` / `parseHex` / `toHex`**
  - README widget list: `ColorPicker`; the TextNode row: run styler

---

## I. Docs

- **NPCs_LD README** (prose-first; tables only where the README already uses them):
  - a new **Text formatting** section (linked in the top index) introducing Markdown in all texts: the syntax in a
    compact table like the Placeholders one; escapes; color and size spans; headings with their sizes; where sizes apply
    and where they are drawn normal size; that JSON objects still work for what Markdown can't say (and that strings
    inside them are plain); the `{t:}` values paragraph; that `\{player}` shows `{player}` unfilled; that `*` pairs
    like on Discord (`2*3 and 4*5`, `(*^_^*)`) and `\*` writes a literal star
  - rewrite the editor bullet at `README.md:52` (Markdown, the toolbar, the color picker, the size menu)
  - `:360` "`&`-codes for color" → "Markdown formatting"
  - `:396` "**Name** (Markdown)"
  - remove every `&`-code mention
- **FORMAT.md**:
  - `:97` comment (`text = Markdown string or text-component object`)
  - the `text`/`speaker`/option/bubble/message/name type cells: "Markdown string or text-component JSON"
  - `:150`, `:300` rewritten, with a new "Text formatting" subsection next to it: grammar summary, escapes, spans, headings,
    size range, canonical form the editor writes, JSON fallback rules ("inside a JSON component object, strings are
    plain text")
  - `progress_label` "Markdown string"
  - `:418`, `:451`, `:499` (`"name": "{#ffaa00}Bram{/}"`), `:509`, `:536-538` (commands take Markdown)
  - `FormatDocTest` keys are unaffected
- **API.md:86**: "`COMPONENT` (Markdown text + the rich text editor)".
- **NPCs_LD CHANGELOG `## Unreleased`**:
  - *Dialogs* (stage 1): "**Markdown text everywhere.**" What it covers (lines, speakers, options, bubbles, messages, NPC
    names, progress labels, `{t:}` values from all three sources), syntax, color spans, JSON files written as Markdown
    strings with objects still read, and one lang key holding a whole styled line.
    The removal sentence: "The `&`-code and `§` formatting is gone: `&6`, `&l`, `&#RRGGBB` now show as typed —
    rewrite them as Markdown (`{#ffaa00}…{/}`, `**…**`)."
  - *Dialogs* (stage 3): "**Headings and text sizes**" (`#`/`##`/`###`/`-#`, `{size:}`, the surfaces, validator warnings).
  - *Editor* (stage 3): the toolbar toggles, the color picker, the size menu, "the 16 color swatches and the `&r` button
    are replaced by one color button".
- **VectorLib**: CHANGELOG (H2), README.
- **`docs/PLAN-inline-placeholders.md`**: no change (historical).
- **Outside both repos**: the user's `npcsld-npc-authoring` skill likely documents text components or `&`-codes. Mention
  it to the user; don't edit it here.

---

## J. Work split

| Stage | Who | Builds with | Ends with |
|---|---|---|---|
| 1. NPCs_LD Markdown core | implementer A | `cd /home/ledok/Projects/Mods/LeDok/Fabric/NPCs_LD && ./gradlew build` against the **current** jars in `NPCs_LD/libs` | green build; `&`-codes gone; the toolbar still inserts old codes (removed in 3) |
| 2. VectorLib (parallel with 1) | implementer B | `cd /home/ledok/Projects/Mods/LeDok/Fabric/VectorLib && ./gradlew build -x syncLibs` | green build; **`NPCs_LD/libs` untouched** |
| 3. Rendering glue and editor UX (after 1 and 2) | implementer C | first stop NPCs_LD's Gradle daemon (`cd /home/ledok/Projects/Mods/LeDok/Fabric/NPCs_LD && ./gradlew --stop`) and make sure no IDE sync holds `NPCs_LD/libs`, then `cd /home/ledok/Projects/Mods/LeDok/Fabric/VectorLib && ./gradlew build` (runs `syncLibs`, overwriting the jars), then `cd /home/ledok/Projects/Mods/LeDok/Fabric/NPCs_LD && ./gradlew build` | full feature |

`syncLibs` is the root-project `Copy` task registered in `VectorLib/build.gradle`. It copies the fabric remapJar,
neoforge jar and common jar into `../NPCs_LD/libs`, and `:fabric:build` and `:neoforge:build` are `finalizedBy` it.
`-x syncLibs` removes it from the task graph, so stage 2 can't swap jars under stage 1's build.

**File ownership.** Stages 1 and 2 are in different repositories and share no file. Stage 3 runs after both and may
touch stage-1 files.

- **Stage 1 (NPCs_LD)**:
  - `util/`: `MarkdownText` (new, including `emphasis`), `TextSize` (new), `Codecs`, `Placeholders`, `PlaceholderArgs`,
    `ItemPlaceholders` (only if it joins literal nodes), `LegacyText` (delete)
  - `dialog/node/`: `DialogNode`, `OptionNode`, `BubbleNode`, `WaitForNode`
  - `dialog/`: `action/MessageAction`, `ServerLang`, `GraphValidator`, `runtime/DialogSession`
  - `network/DialogPayloads` (`NpcMessage`)
  - `npc/`: `NpcData`, `NpcEntity`
  - `NpcCommands`
  - `client/`: `watch/ClientKeyText`, `dialog/ClientLangText` (new), `dialog/ClientMessages` (new),
    `dialog/ComponentSlicer` and `dialog/InlineIcons` only if they join literal nodes (an escaped `{` must stay apart)
  - `client/editor/`: `TextEditor` (mechanical only), `Inspector`, `Forms`, `FormFields`, `NpcPanel`, `LangKeyPicker`,
    `LangKeys`, `StyledPreview`
  - `fabric/.../NpcsLdFabric` and `fabric/.../client/NpcsLdFabricClient`, `neoforge/.../NpcsLdNeoForge` and
    `neoforge/.../client/NeoForgeClientPayloads` (the `NpcMessage` payload)
  - bundled and example JSON listed in F
  - tests: `util/LegacyTextTest` (delete) and the new tests in F
  - docs: `docs/FORMAT.md`, `API.md`, README (Text formatting section, `:360`, `:396`, plus a one-line `:52` fix),
    CHANGELOG Dialogs entry
- **Stage 2 (VectorLib)**:
  - `client/canvas/`: `TextNode` (run styler, `visibleCodepoints`, the measure cache with font-option keys),
    `TextLayout` (new), `Colors`, `widget/ColorPicker` (new, with `clearRecent`)
  - `client/debug/WidgetDemoScreen`
  - tests: `TextLayoutTest`, `ColorsTest`, `ColorPickerTest`
  - `CHANGELOG.md`, `README.md`
- **Stage 3 (NPCs_LD, after the synced build)**:
  - `client/dialog/`: `TextSizes` (new), `InlineIcons`
  - `client/`: `NpcsLdClient`, `DialogScreen`, `ClientDialogState`
  - `client/dialog/DialogPresentation` (typewriter via `visibleCodepoints`)
  - `client/editor/`: `TextEditor` (toolbar), `MarkdownEditing` (new) and its test; `NpcBubbles` only if verification
    finds a gap
  - docs: README editor prose, CHANGELOG Dialogs (sizes) and Editor entries

Handover: stage 1 leaves the `TextSize` API exactly as in B (stage 3 uses `of`, `withPayload`, `payload`, `strip`) and
`MarkdownText.emphasis` as in A. Stage 2 leaves `TextNode.RunStyler` (`scale`, `mute`), `runStyler`, `runScale`,
`visibleCodepoints` and `ColorPicker` exactly as in H. A mismatch is fixed in
stage 3, not by editing the other stage's files during 1 and 2.

## Performance notes

- Parsing happens at codec decode (load, editor open, entity sync change), once per npc_lang value (`ServerLang` cache,
  cleared on reload), once per client translation (`ClientLangText` cache per `Language`), once per server table
  (`LangKeys`), and once per `WaitForNode` label (memo).
- The editor parses per keystroke for the preview, as today's `LegacyText` did.
- `serialize` costs one extra parse (verification) only when encoding: save, export, sync.
- `TextSize.of` is a cached map hit. The per-run styler runs during layout only.
- `TextNode` builds its lines or layout once per text, width, scale, language or font-option change. The typewriter
  only changes `visibleCodepoints`, so it never re-lays out per character.
- **Flagged, existing, fixed here**:
  - unsized `TextNode` called `font.split` in `height`, `width` and `draw` on every call; stage 2's measure cache covers
    the plain path too
  - the history log re-split every entry every frame; stage 3 keeps cached nodes, heights and the scroll total per
    `historyVersion` and width
- Lists stay uncapped. No picker, history or list gets a limit.

## Out of scope

- `§` color prefixes in fixed editor UI labels (`NodeWidget`, `EntryWidget`, `EquipmentPanel`, `PosePanel`,
  `ItemPickScreen`, `KeyReference`, `LangKeyPicker` footer). They are not authored text, vanilla draws them, and no
  feature was built for them. A separate cleanup can swap them for styled components.
- Plain-string fields that stay plain: `note.text`, `group.title`, graph `title`, `comment`, `run_command.command`
  (placeholders only; `{t:}` values are stripped of formatting there).
- Style hover-event tooltips in `TextNode`, and keyboard shortcuts for toolbar tools.
- Plain placeholders inside a client-only translation (no server can fill `{player}` in text it never sees).

## Review notes

The adversarial review raised 24 points. I checked them against the code, the VectorLib sources and the 1.21.1 client
jar's font JSON (`accented.png`: height 12, ascent 10). Applied:

1. `strip` is structural, never a `visit` flatten (B).
2. and 3. No server-side `Language` for messages. All three message kinds go out as an `NpcMessage` payload and are
   resolved and stripped on the client. Titles are now covered, no mixins are needed, and the global chat hooks are
   gone (F).
4. The `{t:}` marker's fallback is `"{t:" + key + "}"` (F).
5. An escaped `{` is its own node, serialized back as `\{` (A step 5, D steps 2, 5 and 6, rows 43–44). The old
   out-of-scope note is removed.
6. The size popup uses the existing `Slider` (double step). `NumberField` is unchanged (G).
7. `-#` is muted by blending the color toward grey with the alpha kept (`RunStyler.mute`), not by opacity (B, C, H2).
8. An `ACCENT` reserve above sized lines, with a test (C step 4, H2).
9. `TextNode.visibleCodepoints` lays out once and reveals by count (C, H2, stage 3 `DialogPresentation`).
10. The TextNode measure cache covers the plain path too, and the history log caches heights and the scroll total (C,
    H2, Performance).
11. The cache key includes `forceUnicodeFont` and `japaneseGlyphVariants` (C, H2).
12. Width is capped at the budget, and block advances are clamped in `InlineIcons` (C).
13. Flanking skips matched span tokens and is judged after span matching (A step 4, row 42).
14. Brace text with markers inside is written with `\{` instead of giving up (D step 5).
15. Strings inside JSON objects and arrays are plain, which E, FORMAT.md, README and a codec test row now say.
16. Carriers merge across `{t:}` via `TextSize.merge`/`splice` (B, F).
17. The toggle reads the state from `MarkdownText.emphasis`, splits the enclosing interval and re-checks the result
    (A API, G).
18. `LangKeys` keeps raw values and flattens newlines after parsing (F).
19. The speaker uses `component()` with its JSON branch (F).
20. `SIZE_OPEN` accepts any plain decimal (up to 4.4 digits), so out-of-range values get the range message (A, F).
21. `ColorPicker.clearRecent()` for tests (H1).
22. `sizeProblem` mentions headings, subtext and color (F).
24. Stage 3 stops the NPCs_LD Gradle daemon and IDE sync before the VectorLib build. Stage 2 owns `visibleCodepoints`,
    the measure cache and the font-option keys (J).

Not applied, or needing no change:

- **23:** only confirms the parse-once chain. Its one gap (the typewriter re-layout) is fixed by 9.
- **6, alternative:** no decimal mode for `NumberField`. `Slider` already covers the popup, so VectorLib gets no extra API.
- **3, alternative:** no `Gui.setTitle` mixins. The payload is simpler and works on both loaders.
- **Emoticons and prices** (`(*^_^*)`, `2*3 and 4*5` turn italic): kept as decision 2 defines. Only the editor hint and
  README now mention `\*`.
