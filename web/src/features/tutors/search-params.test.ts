import test from "node:test";
import assert from "node:assert/strict";
import { DEFAULT_SORT, listQuery, NO_FILTERS, parseSearch, recommendQuery, request, searchQuery, sortOf, type SearchState } from "./search-params.ts";

const HERE = { lat: 21.03, lng: 105.79 };
const parse = (q: string) => parseSearch(new URLSearchParams(q));

test("everything survives a trip through the URL", () => {
  const state: SearchState = {
    filters: { subjects: ["TOAN", "ANH"], level: "THPT", ranks: ["2", "3"], mode: "ONLINE", slots: [{ day: "2", from: "18:00" }, { day: "4", from: "08:30" }], budget: "300000", modeFlexible: true },
    sort: "RANK_ASC", page: 2,
  };
  assert.deepEqual(parse(searchQuery(state).toString()), state);
});
test("no filter, default order and first page need no query", () => {
  assert.equal(searchQuery(parse("")).toString(), "");
  assert.deepEqual(parse("subjects=&mode="), { filters: NO_FILTERS, sort: DEFAULT_SORT, page: 0 }); // the home page form left empty
});
test("the page in the URL counts from 1", () => assert.equal(parse("page=3").page, 2));
test("repeated subjects are merged once", () => assert.deepEqual(parse("subjects=TOAN,ANH&subjects=TOAN").filters.subjects, ["TOAN", "ANH"]));
test("values the API would refuse are dropped", () =>
  assert.deepEqual(parse("mode=HACK&ranks=9,2&sort=PRICE&page=-1&day=8&from=08:00&day=2&from=23:00&day=3"),
    { filters: { ...NO_FILTERS, ranks: ["2"] }, sort: DEFAULT_SORT, page: 0 }));
test("an order that is unknown or retired falls back to popular", () => {
  for (const sort of ["RELEVANCE", "MATCH", "popular", ""]) assert.equal(parse(`sort=${sort}&subjects=TOAN`).sort, "POPULAR");
});
test("a budget that is not a whole amount is dropped", () => {
  for (const b of ["0", "-5", "1.5", "300.000", "abc", "1000000000"]) assert.equal(parse(`budget=${b}`).filters.budget, "");
});
test("accepting the other mode means nothing without a mode", () => {
  assert.equal(parse("modeFlexible=true").filters.modeFlexible, false);
  assert.equal(searchQuery({ ...parse(""), filters: { ...NO_FILTERS, modeFlexible: true } }).toString(), "");
});
test("recommendations need a subject, a level and the first page", () => {
  for (const q of ["", "subjects=TOAN", "level=THPT", "subjects=TOAN&level=THPT&page=2"]) assert.equal(recommendQuery(parse(q), HERE), null);
  assert.equal(recommendQuery(parse("subjects=TOAN&level=THPT&mode=ONLINE&day=2&from=18:00&budget=300000&modeFlexible=true&sort=NEWEST"), HERE),
    "subjects=TOAN&level=THPT&mode=ONLINE&day=2&from=18%3A00&budget=300000&modeFlexible=true");
});
test("the result list does not depend on what only the recommendations use", () => {
  const q = "subjects=TOAN&level=THPT&mode=ONLINE&sort=NEWEST&page=2";
  assert.equal(listQuery(parse(`${q}&budget=300000&modeFlexible=true`)).toString(), listQuery(parse(q)).toString());
});
test("in person nothing is recommended before there is a place, and the other mode is left out until then", () => {
  const q = "subjects=TOAN&level=THPT&modeFlexible=true&mode=";
  assert.equal(recommendQuery(parse(`${q}OFFLINE`), null), null);
  assert.equal(recommendQuery(parse(`${q}ONLINE`), null), "subjects=TOAN&level=THPT&mode=ONLINE");
  assert.equal(recommendQuery(parse(`${q}ONLINE`), HERE), "subjects=TOAN&level=THPT&mode=ONLINE&modeFlexible=true");
});
test("a place never gets into the URL", () => {
  assert.deepEqual(request("/x", "mode=OFFLINE", HERE), { path: "/x", form: "mode=OFFLINE&lat=21.03&lng=105.79" });
  assert.deepEqual(request("/x", "mode=ONLINE", null), { path: "/x?mode=ONLINE" });
});
test("nearest needs lessons in person at a known place", () => {
  assert.equal(sortOf(parse("mode=OFFLINE&sort=NEAREST"), HERE), "NEAREST");
  assert.equal(sortOf(parse("mode=OFFLINE&sort=NEAREST"), null), DEFAULT_SORT);
  assert.equal(sortOf(parse("mode=ONLINE&sort=NEAREST"), HERE), DEFAULT_SORT);
});
