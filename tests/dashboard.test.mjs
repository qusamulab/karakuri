import test from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import vm from "node:vm";

const html = readFileSync(new URL("../integrations/dashboard/index.html", import.meta.url), "utf8");
const js = html.split("<script>")[1].split("</script>")[0];
new vm.Script(js);
const parse = vm.runInNewContext(js.split("// Viewer")[0] + "\nparseTrace");

test("CSV retains quoted commas, line breaks and quotes", () => {
  const a = parse('time_ms,id,value\r\n1,"a,b","a""b\nc"\r\n2,"gold","9007199254740993"');
  assert.equal(a[0].id, "a,b");
  assert.equal(a[0].value, 'a"b\nc');
  assert.equal(a[1].value, "9007199254740993");
});
test("trace validates JSON shape and monotonic time", () => {
  const row={ms:1,id:"gold",value:"120"};
  const doc=points=>JSON.stringify({format:"karakuri.trace.v1",points});
  assert.equal(parse(doc([row]))[0].value,"120");
  assert.throws(()=>parse(doc([row,{...row,ms:0}])));
  assert.throws(()=>parse(doc([{...row,value:120}])));
  assert.throws(()=>parse('time_ms,id,value\n1,"oops'));
});
