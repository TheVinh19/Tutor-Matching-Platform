import type { AcceptedAnswer, QuestionBody, QuestionType } from "@/types/api";

/**
 * An answer is one text whatever the type, the same as on the server (AnswerCode): "B", "AC", "A1B0" (A true, B false; a statement left out is
 * not in it) or what was typed. Letters name the options in the order shown.
 */
export const LETTERS = "ABCDEFGHIJ";

const SHAPE: Partial<Record<QuestionType, RegExp>> = { MULTIPLE_CHOICE: /^[A-J]$/, MULTI_SELECT: /^[A-J]+$/, TRUE_FALSE: /^([A-J][01])+$/ };
export const isAnswer = (type: QuestionType, code: unknown) => typeof code === "string" && (SHAPE[type]?.test(code) ?? true);

/** One option more or less. Null when none is left. */
export const toggled = (code: string | null, letter: string): string | null =>
  [...LETTERS].filter((l) => (l === letter) !== (code ?? "").includes(l)).join("") || null;

/** What the code says about a statement; undefined when it says nothing. */
export const said = (code: string | null, letter: string): boolean | undefined => {
  const at = (code ?? "").indexOf(letter);
  return at < 0 ? undefined : code![at + 1] === "1";
};
export const stated = (code: string | null, letter: string, yes: boolean): string =>
  [...LETTERS].map((l) => [l, l === letter ? yes : said(code, l)] as const).filter(([, v]) => v !== undefined).map(([l, v]) => l + (v ? 1 : 0)).join("");

/** What is right in the letters shown: the options of a body keep letters of their own, in any order. */
export const shownCode = ({ correct, options }: Pick<QuestionBody, "correct" | "options">) =>
  correct && correct.replace(/[A-Z]/g, (id) => LETTERS[options.findIndex((o) => o.id === id)] ?? "");

const NUMBER = /^[+-]?(\d{1,40}([.,]\d{0,40})?|[.,]\d{1,40})$/;
/** How the server reads a typed number (Marking.number), in the way it is written here; null when it is none. One point or comma is the decimal one. */
export function readNumber(text: string): string | null {
  const parts = text.replace(/[ \t\n\v\f\r\u00a0]+/g, "").replaceAll("−", "-").split("/");
  if (parts.length > 2 || parts.some((p) => !NUMBER.test(p))) return null;
  const read = parts.map(plain);
  return read[1] === "0" ? null : read.join("/");
}
function plain(number: string) {
  const [whole, rest = ""] = number.replace(/^[+-]/, "").split(/[.,]/);
  const value = [whole.replace(/^0+(?=.)/, "") || "0", rest.replace(/0+$/, "")].filter(Boolean).join(",");
  return number.startsWith("-") && value !== "0" ? `-${value}` : value;
}

/** An answer in words, for a question about two of them. */
export function sayAnswer(type: QuestionType, code: string): string {
  if (type === "MULTI_SELECT") return [...code].join(", ");
  if (type === "TRUE_FALSE") return [...LETTERS].filter((l) => code.includes(l)).map((l) => `${l} ${said(code, l) ? "đúng" : "sai"}`).join(", ");
  return type === "SHORT_ANSWER" ? `“${code}”` : code;
}

/** "3,5 (sai số 0,1)". */
export const sayAccepted = ({ kind, value, tolerance }: AcceptedAnswer) =>
  kind === "NUMBER" ? `${readNumber(value) ?? value}${tolerance && readNumber(tolerance) !== "0" ? ` (sai số ${readNumber(tolerance) ?? tolerance})` : ""}` : value;
