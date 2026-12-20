// GurtEdit policy. Edit this file, then run /gurtedit reload (no server restart).
// A broken file is rejected on reload and the previous policy stays in force.
// The script has no Java access and a per-call instruction limit. Results are cached per block, so keep calls pure.
//
// exclude(b): a reason string to refuse this block for every edit (checked before the whitelist), or null.
//   Players see the reason in "/gurtedit hand". Blocks priced from their tile entity (Carpenter's frames,
//   ArchitectureCraft shapes) skip exclude(); their pricing lives in Java.
//   b.name "mod:block", b.mod, b.meta, b.is("BlockFalling") (any superclass or interface, simple or full name),
//   b.tileEntity, b.liquid (material), b.power, b.hardness, b.beaconBase, b.enchantPower,
//   b.blockItem (has an ItemBlock), b.doubleSlab.
//
// ignoreVeto(listener): true to ignore a cancel from this Forge listener when GurtEdit checks a break or place as
//   the player. listener is e.g. "com.sk89q.worldedit.forge.ForgeWorldEdit.onBlockBreak", and mod e.g. "worldedit".

function exclude(b) {
  if (b.name === "minecraft:air") return "air";
  if (b.tileEntity) return "has a tile entity";
  if (b.is("BlockFalling")) return "falls";
  if (b.is("BlockLiquid") || b.is("IFluidBlock") || b.liquid) return "fluid";
  if (b.is("IPlantable") || b.is("BlockBush")) return "plant";
  if (b.power) return "redstone";
  if (b.is("BlockPortal")) return "portal";
  if (b.is("BlockIce")) return "melts into water";
  if (b.is("BlockSoulSand")) return "functional (soul sand)";
  if (b.is("BlockLadder") || b.is("BlockVine")) return "climbable";
  if (b.is("BlockWeb")) return "trap";
  if (b.is("BlockDoor") || b.is("BlockFenceGate") || b.is("BlockTrapDoor")) return "door or gate";
  if (b.hardness < 0) return "unbreakable";
  if (b.beaconBase) return "beacon base";
  if (b.enchantPower > 0) return "enchanting power";
  if (!b.blockItem && !b.doubleSlab) return "no block item";
  return null;
}

function ignoreVeto(listener, mod) {
  // WorldEdit cancels breaks while the player holds the wand (a left click selects a corner). GurtEdit's edits are
  // WorldEdit commands, so that is never a protection.
  if (listener.indexOf("com.sk89q.worldedit.forge.ForgeWorldEdit") === 0) return true;
  return false;
}
