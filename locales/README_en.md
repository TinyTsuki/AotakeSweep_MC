<div align="center">

| [中文](../README.md) | [English](README_en.md) | [日本語](README_ja.md) |
|:------------------:|:-----------------------:|:-------------------:|

<img src="../assets/logo.png" alt="Aotake Sweep" width="320" />

# Aotake Sweep

**A timed cleanup mod for Minecraft Forge, Fabric, and NeoForge.**

</div>

---

## Table of Contents

- [Aotake Sweep](#aotake-sweep)
    - [Table of Contents](#table-of-contents)
    - [Meaning](#meaning)
    - [Introduction](#introduction)
    - [Features](#features)
    - [Configuration](#configuration)
        - [Container deposits](#container-deposits)
        - [Manual bulk transfers](#manual-bulk-transfers)
    - [Commands](#commands)
    - [Entity Filter](#entity-filter)
    - [Building](#building)
    - [License](#license)

## Meaning

- **Aotake (竹叶)**: Bamboo leaves have effects like clearing heat and relieving annoyance; green bamboo symbolizes
  freshness, purity, and elegance.
- **Sweep (清)**: To clean, sweep, or clear away.
- **Aotake Sweep (竹叶清)**: With the fresh power of bamboo leaves, sweep away dust and clutter, making the world as
  clean as new, peaceful, and elegant.

## Introduction

This project is for Minecraft Forge, Fabric, and NeoForge servers, providing timed cleanup of dropped items and
configurable entities, plus protective recovery when a chunk exceeds its entity limit.
The mod is required on the server and optional on the client. Players without the client mod can still use server
commands and the primary cleanup features.
Installing the client mod adds dustbin and chunk-vault screens, a configuration editor, themed notifications, and an
inventory quick entry.

This project depends on [Banira Codex](https://github.com/VanillaXin/BaniraCodex_MC), which provides shared
configuration, notifications, screens, localization, permissions, and cross-loader adaptation.

## Features

- **Recycling Strategy**: Optional strategies for handling overflow during garbage collection.
- **Timed Cleanup**: Automatically cleans up dropped items, arrows, etc., at regular intervals.
- **Manual Cleanup**: Allows triggering cleanup via commands, with customizable dimensions and range.
- **Auto Cleanup**: Automatically triggers sweeping when there are too many entities (only sweepable ones) in a chunk.
- **Safe Cleanup**: Configurable whitelist and blacklist, configurable to ignore items on specific blocks.
- **Multi-page Dustbin**: Customizable number of dustbin pages, no more worrying about insufficient capacity.
- **Chunk Vaults**: Keep items recovered from overloaded chunks separate from the global dustbin, with listing, opening,
  and per-player access grants.
- **Custom Filters**: Customize entity filters using [Expressions](#entity-filter) based on your needs.
- **Poor Translation**: Text descriptions might be ambiguous or unclear (not just in English).
- **Poor Code**: Bad code + negligent testing = a bunch of smelly bugs.

## TODO

- [ ] **Heatmap**: Generate a heatmap of item drop frequency based on chunk, coordinates, and item type.

---

## Configuration

Configuration can be changed through the Aotake Sweep configuration editor or by editing the files below. Refer to
in-game tooltips and generated comments for the meaning and valid range of each option.

### Shared Files

- Countdown Message Config: [`config/aotake_sweep-warning.json`](/config/aotake_sweep-warning.json)
- Server Dustbin Data: `world/data/world_trash_data.dat`
- Aotake Sweep World Data: `world/vanilla.xin/aotake_sweep/`
    - Drop Statistics: `drop_stats/*.json` (stored by date, e.g. `2025-02-24.json`)
    - Overloaded Chunk Vaults: `chunk_vault/`
    - Chunk Vault Access Grants: `chunk_vault_grants.json`
- Vanilla Xin Series Common Config: `config/vanilla.xin/common_config.json` (stores shared defaults for language, help
  pagination, and virtual permissions)
- Vanilla Xin Series Player Data: `world/vanilla.xin/playerdata/*.nbt` (stores cleanup-message, result-display, and
  warning-sound preferences)

### Server Configuration Highlights (Dustbin)

- **dustbinPersistent**: Whether to persist dustbin data
- **dropStatsFileLimit**: Maximum number of drop statistics files (by date)
    - `-1`: Disabled
    - `0`: Unlimited
    - `1`–`3650`: Keep the most recent N days of statistics; older files are deleted when exceeded

With persistence enabled, 2.2.0 appends statistics in batches to existing daily JSON files. Set `-1` to stop collection without deleting old files.

### Container deposits

Since 2.2.0, you can route recovered items to storage before they reach the dustbin. The list is empty by default, so existing setups keep working.

1. With configuration permission, aim at the **item input face** of a block within five blocks and run `/aotake config container bind`. The dimension, position and face are saved across restarts.
2. For a network with a backup chest, bind the network interface first, then the chest. Run `/aotake config container list` to see the order and current numbers.
3. Run `/aotake config container unbind 1` to remove the first entry. Numbers start at 1 and shift after removal. To change sides, unbind the block and bind the new face.

**Routing:** Each target receives only the remainder. Full, unavailable or unloaded targets are skipped. Leftovers follow your existing dustbin and overflow settings. Redlisted items selected for removal and items routed to a chunk vault bypass deposits.

**Compatibility:** Tested on Forge 1.19.2 with vanilla chests, AE2 ME Interfaces, RS Interfaces and Sophisticated Storage iron barrels. Other containers need to accept items on the selected side through the loader's standard item API. Fabric 1.16.5 uses vanilla hopper rules. Bind an input port on a powered network with free space. Wait for its input buffer to drain before breaking it, or items may drop.

**Optional configuration:** Edit `depositTargets` in the existing `[base.dustbin]` section of the server's `config/aotake_sweep-common.toml`. This example tries the top of the first block, then the south face of the second.

```toml
depositTargets = ["minecraft:overworld,4,-59,1,up", "minecraft:overworld,1,-59,1,south"]
```

`depositTargets` only inserts items. Keep these blocks out of `dustbinBlockPositions`, which treats them as dustbins that can be emptied. Bindings follow coordinates, so unbind a block before replacing it.

### Manual bulk transfers

No binding is required. **`export` moves items from a dustbin or vault into a container. `import` moves them in the opposite direction.** In the server's `aotake_sweep-common.toml`, `[permission]` → `permissionTransfer` defaults to 4. It allows remote extraction, so grant it only to trusted operators. Players also need access to the selected chunk vault. Run `/aotake chunkvault list` and replace `<id>` with a vault ID.

```text
/aotake transfer dustbin 1+3 export 100 64 200
/aotake transfer dustbin 1-3 import 100 64 200 minecraft:overworld south
/aotake transfer vault <id> all export 100 64 200
/aotake transfer dustbin all tool
/aotake transfer vault <id> 1 tool
```

- **Pages:** Use `1` for a single page, `1+3` for pages 1 and 3, `1-3` for a range or `all` for every available page. Only virtual dustbin pages are supported. Use the displayed page numbers in mixed mode. Block-only mode has no virtual pages.
- **Coordinates:** The target chunk must be loaded. The defaults are the current dimension and the top face. To select a face, specify the dimension first, then `up`, `down`, `north`, `south`, `east` or `west`.
- **Tool:** `tool` gives you a stick that remembers the bin or vault and page selection. Right-click to export or sneak and right-click to import through the clicked face. Each use checks permissions.
- **Capacity and storage:** Transfers run in batches. Excess items stay at the source. Removing the container or losing permission stops the job; completed moves stand. AE2 and RS interfaces can only supply items exposed for automated extraction on that face. Configure stocking or output first if necessary.
- Reducing `dustbinPageLimit` hides extra virtual pages. Restore the limit to access them again. With `dustbinPersistent` disabled, virtual contents do not survive a restart.

### Mod Files

- Common and server-behavior Config: [`config/aotake_sweep-common.toml`](/config/aotake_sweep-common.toml)
- Client Config: [`config/aotake_sweep-client.toml`](/config/aotake_sweep-client.toml)

---

## Commands

By default, use with the prefix `/aotake`.

- **transfer**: [Move items in bulk](#manual-bulk-transfers) between a virtual dustbin or chunk vault and a world container.
- **dustbin**: Open the dustbin.
    - **Arguments**:
        1. `[<Page>]`
- **chunkvault**: Inspect items recovered from overloaded chunks. Chunk vaults are stored separately from the global
  dustbin.
    - **Arguments**:
        1. `list [<Page>]`: List vault IDs.
        2. `open <ID> [<Page>]`: Open a vault.
        3. `grant <ID> <Players>`: Grant players access to a vault.
- **sweep**: Manually trigger sweeping.
    - **Arguments**:
        1. `[<Range>]`
        2. `[<Dimension>]`
- **delay**: Delay the next cleanup trigger time.
    - **Arguments**:
        1. `[<Seconds>]`
- **killitem**: Clean up dropped items.
    - **Arguments**:
        1. `[<Range>] [<Include Entities>] [<Ignore Entity List Filter>]`
        2. `[<Dimension>] [<Include Entities>] [<Ignore Entity List Filter>]`
- **clearcache**: Clear the garbage in the buffer.
- **dropcache**: Clear the garbage in the buffer by dropping them.
- **cleardustbin**: Clear the dustbin.
    - **Arguments**:
        1. `[<Page>]`
- **dropdustbin**: Clear the dustbin by dropping items.
    - **Arguments**:
        1. `[<Page>]`
- **opv**: Grant a player permission to use a specific command.
    - **Arguments**:
        1. `<Operation> <Player> [<Command Type List>]`
- **language**: Set the player's default language.
    - **Arguments**:
        1. `<Language>`
- **config**: Modify configuration. Do not use this command to modify complex `server` and `common` configurations.
    - **Arguments**:
        1. `mode <Mode>`: Reset configuration to a preset mode.
        2. `disable <Disable mod>`: Temporarily disable mod functions.
        3. `player <Config Key> <Config Value>`: Modify player configuration.
        4. `server <Config Key> <Config Value>`: Modify server configuration.
        5. `common <Config Key> <Config Value>`: Modify common configuration.
        6. `container bind` / `container list` / `container unbind <index>`: [Container deposits](#container-deposits)

---

## Entity Filter

For convenience, entity filter expressions are called **`AotakeEL`** below.
Configuration keys that support AotakeEL: `entityList`, `entityRedlist`, `catchEntity`, `chunkCheckEntityList`.

To exclude specific dropped items from scheduled cleanup in `BLACK` mode, compare `itemResource` with the item ID. `resource` is the entity type, which is `minecraft:item` for all dropped items. The [configuration example and cap notes (Chinese)](../examples/entity-rules/#在定时清理中排除指定掉落物) cover both the per-type cap and the separate chunk cleanup list.

Starting with 2.1.1, use `item:minecraft:sand` in an existing rule list to match dropped sand. In AotakeEL, use `==` for equality. On successful loading, expressions in the local server TOML are backed up and replaced with generated script references. See the [examples (Chinese)](../examples/entity-rules/#直接在配置名单中匹配物品).

### Examples

#### Entity ID

1. A specific entity, e.g. arrow `minecraft:arrow`
2. All entities from one mod, e.g. [Diligent Stalker](https://github.com/Mafuyu404/DiligentStalker) `diligentstalker:*`
3. A given entity id in any mod, e.g. arrow `*:arrow`

#### AotakeEL

1. Items processed by a fan in [Create](https://github.com/Creators-of-Create/Create)
   `isItem, createProcessing = [CreateData.Processing.Time] -> isItem && createProcessing != null && createProcessing > 0`
2. Dead ice/fire dragons in [Ice and Fire](https://github.com/AlexModGuy/Ice_and_Fire)
   `resource, dead = <com.github.alexthe666.iceandfire.entity.EntityDragonBase:MODEL_DEAD> -> (resource == 'iceandfire:fire_dragon' || resource == 'iceandfire:ice_dragon') && dead == true`
3. Reflection from the entity root (unlike `<>`: never reads `DataParameter`)
   `t = {persistentData.someKey}, tick -> t != null && tick > 60`
4. Reflection with an explicit declaring class (same class-detection rules as sync paths); segments may use `.` or `:`
   `v = {com.example.Entity:someField:child}` (same as `{com.example.Entity.someField.child}`)

### Notes

1. A rule can be **only** an entity id; see [Entity ID](#entity-id).
2. Entity IDs stay as written and match the same entities as these AotakeEL expressions:
    1. `minecraft:arrow` → `resource -> resource == 'minecraft:arrow'` or
       `namespace, path -> namespace == 'minecraft' && path == 'arrow'`
    2. `diligentstalker:*` → `namespace -> namespace == 'diligentstalker'`
    3. `*:arrow` → `path -> path == 'arrow'`
3. **AotakeEL shape**: `varDecl1, ..., varDeclN -> booleanExpr`
   Commas, `->`, and `=` can be escaped with a leading `\` when they must appear literally.

#### Variable sources (left-hand side)

Each item is either **`name = rhs`** or **`name`** alone (predefined variable). The **rhs** shape selects the source:

| Source               | Example                                                                  | What it does                                                                                                                                                                                                                                                                                                                                                                                                                                  |
|----------------------|--------------------------------------------------------------------------|-----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| **Predefined**       | `resource`, `tick`, `clazz`                                              | Common entity facts (registry id, position, class, taming, …); see **Built-in variables** below. **Cheapest.**                                                                                                                                                                                                                                                                                                                                |
| **Literal**          | `tag = 'foo'`, `tag = "bar"`                                             | Constant strings for comparisons. Negligible cost.                                                                                                                                                                                                                                                                                                                                                                                            |
| **NBT path**         | `t = [SomeMod.Data]` or `t = SomeMod.Data`                               | Reads `entity.getPersistentData()`; numbers → `Number`, collections → arrays, else string; missing key → `null`. **Cost: NBT walk.**                                                                                                                                                                                                                                                                                                          |
| **`<…>` sync path**  | `dead = <pkg.Entity:FLAG>`, `v = <:FLAG>`, `v = <:a:b:0>`, `v = <a:b.c>` | Tries `DataParameter` first; **if the first segment is not a sync key**, falls back to reflection per the path rules below. Each segment can be a **field name, Map key, or list/array index**. **Cost: low when the parameter cache hits; grows with chain depth / reflection.**                                                                                                                                                             |
| **`{…}` reflection** | `x = {field.sub.0}`, `x = {pkg.Entity:field:child}`                      | **Never** reads `DataParameter`. Optional **declaring class FQN** (parsed like `<>`); the first field is read on `entity` in that class context, then nested walk. Without a class, the chain starts at `Entity`; **without a class**, `.` and `:` are equivalent delimiters; use `\.` / `\:` for literal dots/colons. `Optional` / `OptionalInt` / `Atomic*` are normalized for the evaluator. **Cost: similar to a deep reflection chain.** |

**Path parsing (`<>` and `{}` shared)**

- **Declaring class**: Scan from the start; at each **unescaped** `.` or `:`, take the prefix and try `Class.forName`;
  the **longest** successful prefix is the declaring class; the remainder is the field chain (FQN uses `.` only inside
  the class part).
- **When a declaring class is present**: Split the **tail** on unescaped **`.`** and **`:`** (mix allowed).
- **`<>` with no declaring class** (back-compat): Split **only** on unescaped **`:`**; if there is **one** segment, keep
  it **as a whole** (`.` stays part of the name, e.g. `<MODEL_DEAD>` or `<foo.bar>`).
- **`{}` with no declaring class**: Split the full inner path on **`.`** and **`:`** (same as “tail with declaring
  class”), so `a.b.c` or `a:b:c` are easy to write.

#### Logical expression (right-hand side)

Parentheses; `!` `&&` `||`; comparisons and arithmetic; `^` as `Math.pow`; `:>` / `<:` (class hierarchy / `instanceof`
-style checks); `contains`; and a fixed set of `Math.*` helpers (`sqrt`, `abs`, `sin`, …). Names refer to variables
declared on the left.

#### Built-in variables

`namespace`, `path`, `resource` / `location` / `resourceLocation`, `clazz`, `clazzString`, `itemClazz`,
`itemClazzString`, `name`, `displayName`, `customName`, `tick`, `num`, `dim` / `dimension`, `x` / `y` / `z`, `chunkX`,
`chunkZ`, `hasOwner`, `ownerName`. In 2.1, `isItem` identifies dropped-item entities and `itemResource` returns their item ID (`null` for other entities).

#### Performance and caching

- **Per-rule string cache**: The first time each config string appears it is compiled (variable descriptors + expression
  AST) and cached; identical strings are not parsed again.
- **Reuse one `HashMap` per evaluation pass** over the rule list (`clear` between rules) to cut allocations.
- **Path pre-parsing**: `<>` / `{}` paths are split at compile/cache time, not on every entity.
- **`DataParameter` cache key**: **`runtime entity class :: first-part key`**, so different entity types do not share
  the wrong static field key, and a failed resolve on one type does not cache `null` for another type that would
  succeed.
- **Rough cost order**: predefined / literals **<** single `DataParameter` read **<** NBT **≈** deep reflection (`<>`
  chain or `{}`). Put **lighter rules first** to save a little CPU (short-circuit: first match wins).

---

## Building

Minecraft versions and loaders are maintained in separate `forge/*`, `fabric/*`, and `neoforge/*` branches. The docs
branch provides one batch entry for all maintained branches:

```bat
scripts\build-all.bat
```

By default, the script builds every local loader branch and excludes other namespaces such as `dev/*` and
`maintenance/*`. Each branch is built in a detached temporary worktree without switching the current checkout.

List selected branches and validate JDK discovery without running a build:

```bat
scripts\build-all.bat -ListOnly
```

Select branches with glob expressions:

```bat
scripts\build-all.bat -BranchExpression "forge/*"
scripts\build-all.bat -BranchExpression "*/21.1"
scripts\build-all.bat -BranchExpression "forge/*,!forge/16.5"
scripts\build-all.bat -BranchExpression "fabric/18.2"
```

Expressions beginning with `!` exclude matching branches. The previous parameter name `-Branches` remains available as
an alias.

After switching to a single target branch, it can also be built directly:

```bat
gradlew.bat clean test assemble
```

Artifacts are collected under `builds/<mod version>/` in the docs worktree. Regular artifacts require Banira Codex to be
installed separately; artifacts with `-all` in the filename include the matching Banira Codex version.

Minecraft 1.16.5, 1.18.2, 1.19.2, 1.20.1, and 1.21.1 are currently maintained. NeoForge support starts at 1.21.1. Legacy
branches under `maintenance/*` are excluded from routine maintenance.

---

## License

**MIT License**

If you have any questions or suggestions, please submit Issues or Pull requests.
