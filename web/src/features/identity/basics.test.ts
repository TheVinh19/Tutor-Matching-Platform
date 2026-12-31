import assert from "node:assert/strict";
import test from "node:test";
import { basicsWrong, levelOfGrade } from "./basics.ts";

const today = "2026-12-31";
const blank = { fullName: "", phone: "", birthDate: "" };

test("nothing is asked for until it was given once", () => {
  assert.deepEqual(basicsWrong(blank, { fullName: null, phone: null }, today), {});
  assert.deepEqual(Object.keys(basicsWrong(blank, { fullName: "An", phone: "0900000001" }, today)), ["fullName", "phone"]);
});

test("a wrong phone or birth date is named", () => {
  const wrong = (patch: object) => Object.keys(basicsWrong({ ...blank, ...patch }, { fullName: null, phone: null }, today));
  assert.deepEqual(wrong({ phone: "123" }), ["phone"]);
  assert.deepEqual(wrong({ phone: " 0900000001 ", birthDate: today }), []);
  assert.deepEqual(wrong({ birthDate: "2027-01-01" }), ["birthDate"]);
  assert.deepEqual(wrong({ birthDate: "0209-03-14" }), ["birthDate"]);
});

test("the school level follows from the grade", () => {
  assert.deepEqual([1, 5, 6, 9, 10, 12].map(levelOfGrade), ["Tiểu học", "Tiểu học", "THCS", "THCS", "THPT", "THPT"]);
});
