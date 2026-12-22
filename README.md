# GurtEdit

Server-only Forge 1.7.10 mod (owner, 19 Dec 2026): a layer on top of **WorldEdit** (the GTNH fork,
[GTNewHorizons/worldedit-gtnh](https://github.com/GTNewHorizons/worldedit-gtnh) 1.0.3, installed from
`server/config/mods.lock`). The Stargate rules allow WorldEdit for decoration but not for anything functional; this
enforces that in code so nobody has to police it.

Owner's rules (19 Dec): everyone may use it; it only builds (never clears terrain or anything functional; from 20 Dec it only removes player-placed blocks); blocks come
from the **main inventory only** (not backpacks, not AE2); copy and paste are allowed but only place cosmetic blocks.

## How it works

Two layers:

1. **Which commands** (ServerUtilities ranks, written by `server/config/apply-commands.py`). `command.worldedit` lets
   WorldEdit's commands through to WorldEdit's own check, which runs on every command (`CommandRunner`); the
   `WORLDEDIT_ALLOW` list there grants players the building ones: wand and selection, `//set`, `//replace`, `//walls`,
   `//faces`, `//overlay`, `//line`, `//curve`, `//hollow`, `//stack`, `//move`, `/replacenear`, `//copy`, `//cut`,
   `//paste`, `//rotate`, `//flip`, `//undo`, `//redo`, `//cyl`, `//sphere`, `//pyramid`, `//generate`, `/fill`,
   sphere/cylinder/set/clipboard brushes, `//limit`, `//gmask`, `/info` tool. Not granted: teleports (`/up`, `/jumpto`,
   `/thru`, `/ascend`...), `//distr` and `//count` (they would find ores), `//regen`, `/butcher`, `/remove*`, `/drain`,
   `/fix*`, `/snow`, `/thaw`, `/green`, `/ex`, `//setbiome`, light, schematics, snapshots, super pickaxe, other tools,
   `//fast`, unlimited limit. Ops are untouched (WorldEdit's default: ops may do everything).
2. **Which blocks** (this mod). `Gate` subscribes to WorldEdit's `EditSessionEvent` and, for a non-op player, wraps the
   `BEFORE_CHANGE` stage (the last step before the world, which every write passes: commands, brushes, paste, undo,
   redo) in `GurtExtent`. Per block:
   * the new block must be whitelisted and is paid from the main inventory (skipped if the player has none left);
   * what is there must be air, a replaceable plant or snow layer (only cleared when a block is placed there, no
     refund), or a block a **player placed** (owner, 20 Dec: any player's), which is given back (skipped if there is no
     room). World-generated, natural and non-cosmetic blocks are skipped;
   * "player placed" comes from `Placed`: every cosmetic block placed by hand (Forge `PlaceEvent`) or through GurtEdit
     is recorded and forgotten when broken. The record lives in each chunk's NBT (`gurtedit_placed`, 2 bytes a block),
     so it survives restarts and backups. Blocks placed before GurtEdit 1.1 (20 Dec 2026) are not recorded, so they
     can only be mined by hand;
   * the Forge `BreakEvent`/`PlaceEvent` fire as the player, so ServerUtilities claim protection (when
     `grief_protection` is on; it is **off** on this server) and block logging see the edit;
   * entities are never created (pasted mobs, item frames) and biomes are never changed.
   After each edit the player gets one chat line: placed, given back, and what was skipped and why.

WorldEdit limits (`config/worldedit/worldedit.cfg`, set by `apply-commands.py`): 20,000 blocks per edit for players,
radius 50, and every command logged to `config/worldedit/worldedit.log`.

`-Dgurtedit.exemptOps=false` puts ops through the same filter.

## The whitelist

`config/gurtedit-whitelist.txt` (host `~/gtnh/server/config/`, written from the bundled default on first start; edit,
then `/gurtedit reload` as op or console; or, op or console, `/gurtedit allow|natural|deny <mod:name[:meta]|hand>` and
`/gurtedit unlist <pattern>`, which edit the file and reload in one step). Lines `allow|natural|deny <mod:name[:meta]>`, `mod:*` for a whole mod; deny
wins, then natural (place, never remove: it occurs in the world, removing it would be mining). Default: vanilla building
blocks, Chisel, ChiselTones, Ztones; stone, dirt, grass, logs, leaves, netherrack, clay, sandstone:0 and the like are
natural; `Ztones:booster` (speed pad) denied.

Tile entities priced from their NBT (`Price`): ArchitectureCraft shapes (`ArchCraft`, the exact shape item) and
Carpenter's frames (`Carpenters`: block, slope, stairs; the frame item plus every cover, dye and illuminator item, i.e.
exactly what breaking it drops; covers must be whitelisted; overlays refused; the paster becomes owner), and Forge
Microblocks (`Micro`, 1.5: `ForgeMultipart:block`, the microblock items its parts drop; a block holding any other part,
such as a cable, is refused whole). `/gurtedit allow hand` with a microblock in hand lists them.

## The policy script

On top of the list, `config/gurtedit-policy.js` decides (written from `src/main/resources/assets/gurtedit/default-policy.js`
on first start; edit, then `/gurtedit reload`, no restart). It is JavaScript run by an embedded Rhino (shaded into the jar
under `dev.zyros.gurtedit.shadow`), with no Java access and an instruction limit per call. Two functions:

- `exclude(b)`: a reason string to refuse a block type for every edit, or null. The default refuses (other) tile
  entities, falling blocks, fluids, plants, redstone power sources, beacon bases (catches every Chisel metal block),
  enchanting-power blocks, ladders, vines, ice, soul sand, cobwebs, doors and gates, portals, unbreakable blocks and
  blocks without a block item. `b` carries the facts (`name`, `mod`, `meta`, `is("BlockFalling")` over every superclass
  and interface, `tileEntity`, `liquid`, `power`, `hardness`, `beaconBase`, `enchantPower`, `blockItem`, `doubleSlab`).
- `ignoreVeto(listener, mod)`: true to ignore a Forge listener's cancel when GurtEdit checks a break or place as the
  player. The default ignores WorldEdit's own wand veto (it cancels every break while the wand is held).

Answers are cached per block and per listener until the next reload. A reload that fails (syntax error, a missing
function, an endless loop caught by the self-test) is reported with the line and the previous policy stays. An error at
edit time refuses the block (`policy error: ...`) and counts the veto. If the file is broken at startup the bundled
default is used. Pricing of NBT blocks (Carpenter's, ArchitectureCraft) and inventory charging stay in Java.

Resolved on the 2.9.2 pack: 385 blocks allowed (327 Chisel, 41 Ztones, 51 vanilla incl. natural), 34
matched-but-refused (`/gurtedit dump` writes `config/gurtedit-resolved.txt`).

`/gurtedit` for players: help, or (holding a block, or `/gurtedit chisel:marble:3`) whether it is allowed and why not.

## Build

`VERSION=1.0.0 JAVA_HOME=<jdk 21 or 25> ./gradlew --no-daemon build`, then
`cp build/libs/gurtedit-1.0.0.jar dist/GurtEdit.jar` (committed; the image copies it, `server/container/Dockerfile`).
WorldEdit is a `compileOnly` dependency from the GTNH maven. Unit test: `RuleSetTest`.

## Test

`tests/gurtedit/test_ge.py`: a scratch GTNH server (offline, flat world, claims on) with WorldEdit and GurtEdit, real
bot players from `tests/loadtest/bots.js`, RCON to give items and read the world back. Covers paying, refunds, undo,
natural blocks, non-cosmetic blocks, copy/paste, denied commands, claims, ops exemption and a 2,240-block edit.
