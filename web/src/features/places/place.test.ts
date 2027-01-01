import assert from "node:assert/strict";
import { test } from "node:test";
import { checkPlace, fmtKm, inBounds, matchPoint, pinned, placeName, ring, teachesAt, vietnamese, zoomFor } from "./place.ts";

const words = { line: "", detail: "", ward: "", province: "" };

test("only the pin is asked for in a search, the words when an address is saved", () => {
  const point = { lat: 10.7769, lng: 106.7009 };
  assert.deepEqual(checkPlace(point, words, "pin"), {});
  assert.deepEqual(Object.keys(checkPlace(null, words, "pin")), ["point"]);
  assert.deepEqual(Object.keys(checkPlace(point, words, "area")), ["ward", "province"]);
  assert.deepEqual(Object.keys(checkPlace(point, { ...words, ward: " ", province: "Hà Nội" }, "address")), ["line", "ward"]);
});

test("the map stays where its names are right", () => {
  assert.ok(inBounds({ lat: 10.2, lng: 103.96 })); // Phú Quốc
  assert.ok(inBounds({ lat: 8.68, lng: 106.6 })); // Côn Đảo
  assert.ok(!inBounds({ lat: 16.5, lng: 112 })); // Hoàng Sa
  assert.ok(!inBounds({ lat: 48.8, lng: 2.3 }));
});

test("a tutor's point is measured from the middle of a grid square, at most 0.16 km away", () => {
  const home = { lat: 10.7779, lng: 106.6991 };
  const used = matchPoint(home);
  assert.deepEqual(used, { lat: 10.778, lng: 106.7 });
  assert.deepEqual(matchPoint({ lat: 10.7771, lng: 106.6995 }), used);
});

test("the circle closes and is as wide as its radius", () => {
  const corners = ring({ lat: 10.778, lng: 106.7 }, 5);
  assert.deepEqual(corners[0], corners.at(-1));
  const north = Math.max(...corners.map(([, lat]) => lat));
  assert.ok(Math.abs((north - 10.778) * 111.195 - 5) < 0.001);
});

test("names become Vietnamese, road numbers and other layers stay", () => {
  const style = { version: 8, layers: [
    { id: "water", type: "symbol", layout: { "text-field": ["get", "name_en"], "text-size": 12 } },
    { id: "road", type: "symbol", layout: { "text-field": ["to-string", ["get", "ref"]] } },
    { id: "land", type: "fill" },
  ] };
  const { layers } = vietnamese(style) as typeof style;
  assert.deepEqual(layers[0].layout, { "text-field": ["coalesce", ["get", "name:vi"], ["get", "name"]], "text-size": 12 });
  assert.equal(layers[1], style.layers[1]);
  assert.equal(layers[2], style.layers[2]);
});

test("a pin needs the streets in view, and zooming out around it keeps it", () => {
  const home = { lat: 10.7779, lng: 106.6991 };
  assert.equal(pinned(home, 12, null), null);
  assert.deepEqual(pinned(home, 14, null), home);
  assert.deepEqual(pinned(home, 11, home), home);
  assert.equal(pinned({ lat: 10.79, lng: 106.6991 }, 11, home), null);
  assert.equal(pinned({ lat: 16.5, lng: 112 }, 16, null), null);
});

test("every radius fits on the map at a zoom it allows", () => {
  for (const km of [2, 5, 20]) assert.ok(zoomFor(km, 10.8) >= 9 && zoomFor(km, 10.8) < 15, `${km} km`);
  assert.ok(zoomFor(20, 21) < zoomFor(5, 21));
});

test("a place and a tutor's area read as people say them", () => {
  assert.equal(placeName({ line: "12 Xuân Thủy", ward: "Cầu Giấy", province: "Hà Nội" }), "12 Xuân Thủy, Cầu Giấy, Hà Nội");
  assert.equal(placeName({ line: "", ward: "", province: "" }), "Vị trí đã ghim trên bản đồ");
  assert.deepEqual([fmtKm(0), fmtKm(3)], ["Cách dưới 1 km", "Cách khoảng 3 km"]);
  assert.equal(teachesAt({ teachingMode: "FLEX", ward: "Cầu Giấy", province: "Hà Nội" }), "Cầu Giấy, Hà Nội");
  assert.equal(teachesAt({ teachingMode: "ONLINE", ward: "Cầu Giấy", province: "Hà Nội" }), null);
  assert.equal(teachesAt({ teachingMode: "OFFLINE", ward: null, province: null }), null);
});
