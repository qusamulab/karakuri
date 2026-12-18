// This function runs in a fresh AndroidX JavaScript isolate. Only plain data crosses the boundary.
(function runKarakuri(rows, script) {
  "use strict";
  const table = new Map(rows.map(([id, raw, frozen, type, label, min, max, history]) =>
    [id, { raw, frozen, type, label, min, max, history }]));
  const changed = new Set();

  function field(id) {
    if (!table.has(id)) throw Error("Unknown ID: " + String(id));
    return table.get(id);
  }

  function decode(type, raw) {
    const n = Number(raw);
    return type === "LONG" && !Number.isSafeInteger(n) ? BigInt(raw) : n;
  }

  function get(id) {
    const row = field(id);
    return decode(row.type, row.raw);
  }

  function set(id, n) {
    const row = field(id);
    if (typeof n !== "bigint" && (typeof n !== "number" || !Number.isFinite(n))) {
      throw Error("Expected a number for " + id);
    }
    if (row.type === "LONG" && typeof n === "number" && !Number.isSafeInteger(n)) {
      throw Error("Use BigInt for LONG values outside the safe integer range.");
    }
    row.raw = String(n);
    changed.add(id);
    return get(id);
  }

  function add(id, by) {
    const current = get(id);
    if (field(id).type === "LONG") {
      if (typeof by !== "bigint" && !Number.isSafeInteger(by)) {
        throw Error("Expected an integer or BigInt for " + id);
      }
      return set(id, BigInt(current) + BigInt(by));
    }
    return set(id, current + by);
  }

  function freeze(id, on = true) {
    if (typeof on !== "boolean") throw Error("Pass true or false to freeze().");
    field(id).frozen = on;
    changed.add(id);
  }

  const ids = () => Array.from(table.keys());
  const game = Object.freeze({
    ids, get, set, add, freeze,
    find: value => ids().filter(id => get(id) === value),
    watched: () => ids().filter(id => field(id).history.length > 0),
    history(id) {
      const { type, history } = field(id);
      return history.map(value => decode(type, value));
    },
    info(id) {
      const { label, type, min, max, frozen } = field(id);
      return { id, label, type, min, max, frozen, value: get(id) };
    }
  });

  let log = "";
  const console = Object.freeze({
    log(...args) {
      if (log.length >= 4096) return;
      const text = args.map(v => typeof v === "object"
        ? JSON.stringify(v, (_, x) => typeof x === "bigint" ? String(x) : x)
        : String(v)).join(" ");
      log += (text + "\n").slice(0, 4096 - log.length);
    }
  });

  const result = script(game, console);
  if (result && typeof result.then === "function") throw Error("Use synchronous JavaScript.");
  const edits = Array.from(changed, id => [id, field(id).raw, field(id).frozen]);
  return JSON.stringify({ log, edits });
})
