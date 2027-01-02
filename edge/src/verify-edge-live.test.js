import { describe, expect, it } from "vitest";
import { hasValidTitleCatalog } from "../scripts/verify-edge-live.mjs";
import { titlesForBody } from "./title-read.js";

const EMPTY_COUNTS = { sponsor: 0, plans: 0, comments: 0, targets: 0, staff: false, founder: false };
const REQUIRED_KEYS = [
  "sponsor", "founder", "author", "reviewer_10", "reviewer_50", "reviewer_200", "staff",
  "promotion_ambassador_l1", "promotion_ambassador_l2", "promotion_ambassador_l3",
];

function catalog(manual = []) {
  return titlesForBody("synthetic-smoke-user", EMPTY_COUNTS, manual).items;
}

describe("live smoke title catalog contract", () => {
  it("accepts the current catalog including all three promotion levels", () => {
    expect(hasValidTitleCatalog(catalog())).toBe(true);
  });

  it("accepts additional custom manual grants", () => {
    expect(hasValidTitleCatalog(catalog(["社区之星 / A&B", "特别贡献者"]))).toBe(true);
  });

  it.each(REQUIRED_KEYS)("rejects a catalog missing required key %s", (key) => {
    expect(hasValidTitleCatalog(catalog().filter((item) => item.key !== key))).toBe(false);
  });

  it("rejects duplicate keys even when all required titles are present", () => {
    const items = catalog();
    expect(hasValidTitleCatalog([...items, { ...items[0] }])).toBe(false);
  });

  it.each([[undefined], [null], [{}], [[]], ["titles"]])("rejects a missing or malformed catalog: %j", (items) => {
    expect(hasValidTitleCatalog(items)).toBe(false);
  });

  it.each([[null], [[]], ["title"], [1]])("rejects a malformed additional item: %j", (item) => {
    expect(hasValidTitleCatalog([...catalog(), item])).toBe(false);
  });

  it.each([
    ["key", ""], ["key", null],
    ["label", ""], ["label", null],
    ["variant", ""], ["variant", 1],
    ["desc", null], ["how", false], ["unit", 1],
    ["need", 0], ["need", -1], ["need", 1.5], ["need", "1"], ["need", Infinity],
    ["value", -1], ["value", 2], ["value", 0.5], ["value", "0"], ["value", NaN],
    ["have", "false"], ["have", null],
  ])("rejects an invalid %s field (%j)", (field, value) => {
    const items = catalog();
    items[0] = { ...items[0], [field]: value };
    expect(hasValidTitleCatalog(items)).toBe(false);
  });

  it("applies the field contract to custom manual grants too", () => {
    const items = catalog(["社区之星"]);
    items.at(-1).have = "true";
    expect(hasValidTitleCatalog(items)).toBe(false);
  });
});
