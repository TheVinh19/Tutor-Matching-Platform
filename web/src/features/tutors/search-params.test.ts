import test from "node:test";
import assert from "node:assert/strict";
import { filtersFromParams } from "./search-params.ts";

test("reads a comma list and a valid mode", () =>
  assert.deepEqual(filtersFromParams({ subjects: "MATH,ENG", mode: "ONLINE" }), { subjects: ["MATH", "ENG"], mode: "ONLINE" }));
test("empty and unknown values fall back to no filter", () =>
  assert.deepEqual(filtersFromParams({ subjects: "", mode: "HACK" }), { subjects: [], mode: "" }));
test("repeated subjects params are merged", () =>
  assert.deepEqual(filtersFromParams({ subjects: ["MATH", "PHYS"] }).subjects, ["MATH", "PHYS"]));
test("repeated mode takes the first value", () =>
  assert.equal(filtersFromParams({ mode: ["OFFLINE", "ONLINE"] }).mode, "OFFLINE"));
