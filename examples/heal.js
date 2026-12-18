// Run once after combat. Spend a potion only if healing is possible.
const hp = game.info("hp");
const potions = game.info("potion");
if (hp.frozen || potions.frozen) {
  console.log("Unfreeze HP and potions first.");
} else if (hp.value < Number(hp.max) && potions.value > 0) {
  const next = Math.min(Number(hp.max), hp.value + game.get("heal"));
  game.set("hp", next);
  game.add("potion", -1);
  console.log("Recovered", next - hp.value, "HP");
} else {
  console.log("Full health or no potions left.");
}
