import assert from "node:assert/strict";
import { test } from "node:test";
import { mathParts } from "../../../lib/math.ts";
import { compare, type Piece } from "./diff.ts";

const written = (p: Piece) => (p.math ? `$${p.text}$` : p.text);
const marked = (pieces: Piece[]) => pieces.map((p) => (p.changed ? `[${written(p)}]` : written(p))).join("");
const both = (a: string, b: string) => {
  const d = compare(mathParts(a), mathParts(b));
  return d && [marked(d.before), marked(d.after)];
};

test("only the words that differ are marked", () => {
  assert.deepEqual(both("Tìm nghiệm lớn của phương trình", "Tìm nghiệm nhỏ của phương trình"), ["Tìm nghiệm [lớn] của phương trình", "Tìm nghiệm [nhỏ] của phương trình"]);
  assert.deepEqual(both("Tính giá trị", "Tính nhanh giá trị"), ["Tính giá trị", "Tính [nhanh] giá trị"]);
});

test("a formula changes as a whole", () => {
  assert.deepEqual(both("Giải phương trình $x^2 - 5x + 6 = 0$ nhé", "Giải phương trình $x^2 - 7x + 6 = 0$ nhé"),
    ["Giải phương trình [$x^2 - 5x + 6 = 0$] nhé", "Giải phương trình [$x^2 - 7x + 6 = 0$] nhé"]);
  // A formula and the same letters as plain text are not the same.
  assert.deepEqual(both("Cho số $x$ và y dương", "Cho số x và y dương"), ["Cho số [$x$] và y dương", "Cho số [x] và y dương"]);
});

test("neighbouring changes are one mark", () => {
  assert.deepEqual(both("Lan có ba quả cam trong giỏ", "Lan có năm chiếc bút trong giỏ"), ["Lan có [ba quả cam] trong giỏ", "Lan có [năm chiếc bút] trong giỏ"]);
});

test("two texts with little in common are not compared word by word", () => {
  assert.equal(both("Tam giác ABC vuông tại A", "Phương trình nào có nghiệm kép"), null);
  assert.equal(both("", "Mới"), null);
  assert.equal(both("Vì $2^2 = 4$.", "$y = 74$."), null); // only the full stop
  assert.deepEqual(both("Như nhau", "Như nhau"), ["Như nhau", "Như nhau"]);
});

test("the pieces put together are the text itself", () => {
  const text = "  Dòng một\n\nDòng $a  +  b$ hai  ";
  const d = compare(mathParts(text), mathParts("Dòng một Dòng $a  +  b$ ba"));
  assert.equal(d?.before.map(written).join(""), text);
});
