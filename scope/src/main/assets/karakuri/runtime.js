// This function runs in a fresh AndroidX JavaScript isolate. Only plain data crosses the boundary.
(function runKarakuri(rows, script, event) {
  "use strict";
  const table = new Map(rows.map(([id, raw, frozen, type, label, min, max, history]) =>
    [id, { raw, frozen, type, label, min, max, history }]));
  const changed = new Set();

  function field(id) {
    if (!table.has(id)) throw Error("Unknown ID: " + String(id));
    return table.get(id);
  }

  function decode(type, raw) {
    if (type === "BOOLEAN") return raw === "true";
    if (type === "STRING") return raw;
    const n = Number(raw);
    return type === "LONG" && !Number.isSafeInteger(n) ? BigInt(raw) : n;
  }

  function get(id) {
    const row = field(id);
    return decode(row.type, row.raw);
  }

  function set(id, n) {
    const row = field(id);
    if (row.type === "STRING" || row.type === "BOOLEAN") {
      if (typeof n !== row.type.toLowerCase()) throw Error("Expected " + row.type + " for " + id);
    } else if (typeof n !== "bigint" && (typeof n !== "number" || !Number.isFinite(n))) {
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
    if (!["number","bigint"].includes(typeof current)) throw Error("Cannot add to " + id);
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
    ids, get, set, add, freeze, event: event ?? "manual",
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

  const widgets = [];
  function emit(type, label, value = "", target = "") {
    if (widgets.length >= 24) throw Error("Maximum of 24 widgets");
    widgets.push([type, String(label).slice(0,128), String(value), String(target)]);
  }
  const ui = Object.freeze({
    text: label => emit("text", label),
    meter(label, value, max = 100) {
      if (!Number.isFinite(value) || !Number.isFinite(max) || max <= 0) throw Error("Invalid meter");
      emit("meter", label, Math.min(1,Math.max(0, value / max)));
    },
    button(label, id, value) { field(id); emit("button", label, value, id); }
  });
  let result;
  try { result = script(game, console, ui); }
  catch (error) {
    const where = /karakuriUser[^\n]*?:(\d+):\d+/.exec(String(error.stack));
    if (where) throw Error("Line " + Math.max(1, Number(where[1])-1) + " · " + error.message);
    throw error;
  }
  if (result && typeof result.then === "function") throw Error("Use synchronous JavaScript.");
  const edits = Array.from(changed, id => [id, field(id).raw, field(id).frozen]);
  return JSON.stringify({ log, edits, widgets });
})
