import { LETTERS, said } from "../questions/answer-code.ts";
import { plainToRich } from "../../../lib/rich.ts";
import type { DraftQuestion, QuestionBody, QuestionType } from "@/types/api";

export const MAX_OPTIONS = LETTERS.length;
export const hasOptions = (type: QuestionType) => type === "MULTIPLE_CHOICE" || type === "MULTI_SELECT" || type === "TRUE_FALSE";

/** A new question of this type, with nothing in it. */
export function blankBody(type: QuestionType): QuestionBody {
  const body: QuestionBody = { format: "PLAIN", options: [], correct: null, rule: null, accepted: [], fixedOrder: false, rubric: [], paper: null };
  if (hasOptions(type)) body.options = [...LETTERS.slice(0, 4)].map((id) => ({ id, text: "" }));
  if (type === "SHORT_ANSWER") body.accepted = [{ kind: "NUMBER", value: "", tolerance: null, matchCase: false, spaces: null }];
  return body;
}

/** The body with these of its options, in this order. They are lettered anew, and the right answer goes along. A new option has an id no other has. */
export function withOptions(body: QuestionBody, type: QuestionType, options: QuestionBody["options"]): QuestionBody {
  const moved = options.map((o, i) => [LETTERS[i], body.options.some((x) => x.id === o.id) ? o.id : null] as const);
  const correct = type === "TRUE_FALSE"
    ? moved.map(([now, was]) => { const yes = was === null ? undefined : said(body.correct, was); return yes === undefined ? "" : now + (yes ? 1 : 0); }).join("")
    : moved.filter(([, was]) => was !== null && body.correct?.includes(was)).map(([now]) => now).join("");
  return {
    ...body, options: options.map((o, i) => ({ id: LETTERS[i], text: o.text })), correct: correct || null,
    rule: body.rule === "STEPS" && options.length !== 4 ? null : body.rule, // a scale for four statements
  };
}

export const plainBody = (options: string[], correct: string | null): QuestionBody =>
  ({ ...blankBody("MULTIPLE_CHOICE"), options: options.map((text, i) => ({ id: LETTERS[i], text })), correct });

export const richBody = (body: QuestionBody): QuestionBody =>
  body.format === "RICH" ? body : { ...body, format: "RICH", options: body.options.map((o) => ({ ...o, text: plainToRich(o.text) })) };

/** What to change to have all texts of the question in the format RICH, saying what they say now. */
export const enriched = ({ content, explanation, body }: Pick<DraftQuestion, "content" | "explanation" | "body">): Partial<Pick<DraftQuestion, "content" | "explanation" | "body">> =>
  body.format === "RICH" ? {} : { content: plainToRich(content), explanation: plainToRich(explanation), body: richBody(body) };

/** One right option among four in plain text: all that homework and AI work with (QuestionBody.classic). */
export const isClassic = ({ type, body }: Pick<DraftQuestion, "type" | "body">) =>
  type === "MULTIPLE_CHOICE" && body.format === "PLAIN" && body.paper === null && body.options.map((o) => o.id).join("") === "ABCD";
