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
  ["heal", "30", false, "INT", "Heal", "0", "100", []]
];
function run(code) {
  const program = runtime + "(" + JSON.stringify(rows) + ', function(game, console) {\n"use strict";\n' + code + "\n})";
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
