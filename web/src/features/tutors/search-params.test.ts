import test from "node:test";
import assert from "node:assert/strict";
import { DEFAULT_SORT, NO_FILTERS, parseSearch, searchQuery, type SearchState } from "./search-params.ts";

const parse = (q: string) => parseSearch(new URLSearchParams(q));

test("everything survives a trip through the URL", () => {
  const state: SearchState = {
    filters: { subjects: ["TOAN", "ANH"], level: "THPT", ranks: ["2", "3"], mode: "ONLINE", area: "HN-CG", slots: [{ day: "2", from: "18:00" }, { day: "4", from: "08:30" }] },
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
test("an order that is unknown, retired or not built yet falls back to popular", () => {
  for (const sort of ["RELEVANCE", "MATCH", "popular", ""]) assert.equal(parse(`sort=${sort}&subjects=TOAN`).sort, "POPULAR");
});
