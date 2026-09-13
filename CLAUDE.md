# NPCs_LD — notes for Claude Code sessions

NPC + dialog-graph mod for Minecraft 1.21.1, Fabric and NeoForge, Mojmap, MultiLoader layout
(`common/` is ~95% of the code; `fabric/` and `neoforge/` are thin glue). Part of the LeDok "Fallen Eden"
modpack; sibling repos `../VectorLib` (UI/canvas lib, jars copied into `libs/`) and `../BusyLib`.

## Read first
- `README.md` — user-facing docs; keep it accurate when behaviour changes.
- `docs/FORMAT.md` — generated hand-authoring reference for every node / condition / action / preset key
  and its defaults. Update it when you change a codec (field, default, validation); `FormatDocTest`
  fails the build when a vanilla type or codec field key is missing from it (defaults/prose stay manual).
- `docs/ISSUES-2026-09-12.md` — audit of README-vs-code gaps; section A has a status block, section B
  (README gaps) is still open.
- `CHANGELOG.md` — add an entry under `## Unreleased` for every behaviour change, in the existing style.
- `API.md` — the addon API (`NpcsLdAddon` / `NpcsLdClientAddon`); keep in sync when it changes.

## Build & test
- `./gradlew build` builds all three modules and runs the unit tests (`common/src/test`, JUnit 5).
  `:common:build`, `:fabric:build`, `:neoforge:build` individually when iterating.
- Tests need `Bootstrap.bootStrap()` + `NpcsLd.bootstrapTypes()` (see any existing test's `@BeforeAll`).
- Dev runs: `./gradlew :fabric:runClient` / `:neoforge:runClient`; run dirs are git-ignored.
- After any change run the full build before reporting done. Codec changes: add/extend a test in
  `common/src/test/java/net/ledok/npcsld/dialog/` — round trips must stay byte-stable.

## Conventions that matter
- Everything serialized is a Mojang Codec; enums via `Codecs.lowercaseEnum`. Type ids are namespaced
  (`npcs_ld:flag`). Unknown values should be clean `DataResult` errors, never thrown exceptions.
- Validator (`GraphValidator`) never throws. ERRORs block saving from the editor (client pre-check +
  `EditorServer`); loading stays permissive so a broken file can be opened and fixed in-game.
- `NpcData` is immutable with `with*` methods; the entity syncs it as one compound. NPC `scale` is driven by
  the vanilla `minecraft:generic.scale` attribute (set in `NpcEntity.setData`), not by the renderer.
- Server code must not touch client classes (`client/` package); dedicated servers load `common` too.
- Compat integrations live in `compat/<mod>/` (common) or `fabric/.../compat/` and register only when the
  mod is present; each has a `*Client` class for editor forms.
- Commands are all under `/npcs_ld` and require op level 2. Preset/dialog ids in commands use
  `ResourceLocationArgument`.
- Docs are prose-first; don't add bullet lists to README sections that are written as paragraphs.
