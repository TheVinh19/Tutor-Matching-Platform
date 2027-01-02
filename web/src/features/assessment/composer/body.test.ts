import assert from "node:assert/strict";
import { test } from "node:test";
import { blankBody, isClassic, withOptions } from "./body.ts";

const four = (correct: string) => ({ ...blankBody("MULTI_SELECT"), options: ["một", "hai", "ba", "bốn"].map((text, i) => ({ id: "ABCD"[i], text })), correct });

test("the right answer stays with its text when options go, come or move", () => {
  const body = four("BD");
  const without = withOptions(body, "MULTI_SELECT", body.options.filter((o) => o.text !== "hai"));
  assert.deepEqual([without.options.map((o) => o.id + o.text), without.correct], [["Amột", "Bba", "Cbốn"], "C"]);
  const turned = withOptions(body, "MULTI_SELECT", [...body.options].reverse());
  assert.equal(turned.correct, "AC");
  const more = withOptions(body, "MULTI_SELECT", [...body.options, { id: "", text: "" }]);
  assert.deepEqual([more.options.at(-1), more.correct], [{ id: "E", text: "" }, "BD"]);
  assert.equal(withOptions(four("B"), "MULTIPLE_CHOICE", body.options.filter((o) => o.id !== "B")).correct, null);
});

test("so do statements with their true or false", () => {
  const body = four("A1B0C1D0");
  assert.equal(withOptions(body, "TRUE_FALSE", [body.options[3], body.options[0], { id: "", text: "" }]).correct, "A0B1");
});

test("AI works with four plain options only", () => {
  assert.equal(isClassic({ type: "MULTIPLE_CHOICE", body: blankBody("MULTIPLE_CHOICE") }), true);
  assert.equal(isClassic({ type: "MULTI_SELECT", body: blankBody("MULTI_SELECT") }), false);
  assert.equal(isClassic({ type: "MULTIPLE_CHOICE", body: { ...blankBody("MULTIPLE_CHOICE"), format: "RICH" } }), false);
});
