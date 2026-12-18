import test from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { runInNewContext } from "node:vm";

// Run only the bundled runtime and repository fixtures. Device-side scripts use AndroidX.
const runtime = readFileSync(new URL("../scope/src/main/assets/karakuri/runtime.js", import.meta.url), "utf8");
const rows = [
  ["hp", "85", false, "INT", "HP", "0", "100", ["100", "85"]],
  ["gold", "120", false, "INT", "Gold", "0", "99999999", ["120"]],
  ["score", "9007199254740993", false, "LONG", "Score", "0", "9223372036854775807", ["9007199254740993"]],
  ["potion", "3", false, "INT", "Potions", "0", "999", []],
  ["player", "Kai", false, "STRING", "Player", "0", "32", []],
  ["sunny", "true", false, "BOOLEAN", "Sunny", "0", "1", []],
  ["heal", "30", false, "INT", "Heal", "0", "100", []]
];
function run(code, event = "manual") {
  const program = 'function karakuriUser(game, console, ui) { "use strict";\n' + code + "\n}\n" +
    runtime + "(" + JSON.stringify(rows) + ",karakuriUser," + JSON.stringify(event) + ")";
  return JSON.parse(runInNewContext(program, {}, {timeout: 1000}));
}
function example(name) {
  return run(readFileSync(new URL("../examples/" + name + ".js", import.meta.url), "utf8"));
}

test("history is independent of proposed writes and returned arrays", () => {
  const result = run(`
    game.history("hp").pop();
    game.set("hp", 90);
    console.log(game.watched(), game.history("hp"), game.history("heal"));
  `);
  assert.equal(result.log.trim(), '["hp","gold","score"] [100,85] []');
  assert.deepEqual(result.edits, [["hp", "90", false]]);
});
test("LONG math is exact across the safe integer boundary", () => {
  assert.deepEqual(run('game.add("score", 10)').edits, [["score", "9007199254741003", false]]);
  assert.deepEqual(run('game.set("score", 12); game.add("score", 2n)').edits, [["score", "14", false]]);
  assert.throws(() => run('game.set("score", 9007199254740992)'), /BigInt/);
});
test("bad inputs fail and async results are rejected", () => {
  assert.throws(() => run('game.get("missing")'), /Unknown ID/);
  assert.throws(() => run('game.set("hp", NaN)'), /number/);
  assert.throws(() => run('game.freeze("hp", 1)'), /boolean|true/);
  assert.throws(() => run('return Promise.resolve(1)'), /synchronous/);
});
test("one edit per field and bounded output", () => {
  const result = run('game.add("hp", 1); game.freeze("hp"); console.log("a".repeat(6000));');
  assert.deepEqual(result.edits, [["hp", "86", true]]);
  assert.equal(result.log.length, 4096);
});
test("bundled examples use the shipped runtime", () => {
  assert.deepEqual(example("boost").edits, [["gold","620",false], ["hp","100",true]]);
  assert.deepEqual(example("heal").edits, [["hp","100",false], ["potion","2",false]]);
  assert.deepEqual(example("inspect").edits, []);
  assert.deepEqual(example("unfreeze").edits, []);
  assert.match(example("watch").log, /HP 100 → 85/);
});

test("typed fields round-trip and reject incompatible updates", () => {
  const result = run('game.set("player", "あ"); game.set("sunny", !game.get("sunny"));');
  assert.deepEqual(result.edits, [["player","あ",false],["sunny","false",false]]);
  assert.throws(() => run('game.set("sunny",1)'), /BOOLEAN/);
  assert.throws(() => run('game.add("player",1)'), /Cannot add/);
});
test("events and declarative UI produce data only", () => {
  const r = run('ui.text(game.event); ui.meter("HP",game.get("hp")); ui.button("Heal","hp",100)', "action:Heal");
  assert.deepEqual(r.widgets, [["text","action:Heal","",""],["meter","HP","0.85",""],["button","Heal","100","hp"]]);
  assert.deepEqual(r.edits, []);
  assert.throws(() => run('ui.meter("hp",2,0)'), /Invalid meter/);
  assert.throws(() => run('for (let n=0;n<25;n++) ui.text(n)'), /24 widgets/);
});
test("runtime errors point to the original editor line", () => {
  assert.throws(() => run('console.log(1);\ngame.get("unknown")'), /Line 2/);
});
