// Restore health, freeze it and award 500 gold.
const before = game.get("gold");
game.add("gold", 500);
game.set("hp", 100);
game.freeze("hp");
console.log("Gold", before, "→", game.get("gold"));
console.log("Player HP", game.get("hp"));
