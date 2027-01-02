import { readNumber, said } from "../questions/answer-code.ts";
import { mathParts } from "../../../lib/math.ts";
import { plainToRich, rich, type Inline } from "../../../lib/rich.ts";
import { blankBody, hasOptions } from "./body.ts";
import type { AcceptedAnswer, DraftQuestion, QuestionBody, QuestionType, TextFormat } from "@/types/api";

type Typed = Pick<DraftQuestion, "type" | "body">;
const MAX_SHORT = 200; // the server takes no longer answer

/** The question as another type, keeping what the new type can hold. lost: what it cannot, in words. */
export function convert({ type, body }: Typed, to: QuestionType): { question: Typed; lost: string[] } {
  const lost: string[] = [];
  const next: QuestionBody = { ...blankBody(to), format: body.format, paper: body.paper };
  const filled = body.options.filter((o) => o.text.trim());
  const right = type === "TRUE_FALSE" ? body.options.filter((o) => said(body.correct, o.id)).map((o) => o.id).join("") : body.correct ?? "";
  if (hasOptions(type) && hasOptions(to)) {
    next.options = body.options;
    next.fixedOrder = to !== "TRUE_FALSE" && body.fixedOrder;
    if (to === "TRUE_FALSE") next.correct = right ? body.options.map((o) => o.id + (right.includes(o.id) ? 1 : 0)).join("") : null;
    else if (to === "MULTI_SELECT" || right.length === 1) next.correct = right || null;
    else if (right.length > 1) lost.push(`${right.length} đáp án đúng, bạn chọn lại một đáp án`);
  } else if (hasOptions(type)) {
    const answer = to === "SHORT_ANSWER" && type !== "TRUE_FALSE" && right.length === 1 ? short(body.options.find((o) => o.id === right)!.text, body.format) : null;
    if (answer) next.accepted = [answer];
    const gone = filled.length - (answer ? 1 : 0);
    if (gone > 0) lost.push(`${gone} ${type === "TRUE_FALSE" ? "ý" : "phương án"}${answer ? "" : right ? " và đáp án đúng" : ""}`);
  } else if (type === "SHORT_ANSWER") {
    const accepted = body.accepted.filter((a) => a.value.trim());
    const kept = to === "MULTIPLE_CHOICE" || to === "MULTI_SELECT" ? accepted[0] : undefined;
    if (kept) {
      next.options = next.options.map((o, i) => (i === 0 ? { ...o, text: body.format === "RICH" ? plainToRich(kept.value) : kept.value } : o));
      next.correct = "A";
    }
    const gone = accepted.length - (kept ? 1 : 0);
    if (gone > 0) lost.push(`${gone} đáp án được chấp nhận`);
    if (kept?.tolerance) lost.push("sai số cho phép");
  } else if (body.rubric.length > 0) lost.push(`${body.rubric.length} tiêu chí chấm`);
  if (body.rule && body.rule !== "ALL_OR_NOTHING" && type !== to) lost.push("cách chấm đã chọn");
  return { question: { type, body, ...(type !== to && { type: to, body: next }) }, lost: type === to ? [] : lost };
}

/** An option as what the learner types; null if that cannot be typed, such as a picture or a formula with commands. */
function short(text: string, format: TextFormat): AcceptedAnswer | null {
  const value = (format === "RICH" ? words(text) : mathParts(text).map((p) => p.text).join("")).trim();
  if (!value || value.length > MAX_SHORT || /[\\{}^_]|\]\(file:/.test(value)) return null;
  return { kind: readNumber(value) === null ? "TEXT" : "NUMBER", value, tolerance: null, matchCase: false, spaces: null };
}

/** What formatted text says; empty when it is more than words, such as a list or a picture. */
function words(text: string): string {
  const [block, ...more] = rich(text);
  const say = (parts: Inline[]): string[] => parts.flatMap((p) => ("children" in p ? say(p.children) : p.kind === "image" ? ["](file:"] : [p.text]));
  return block?.kind === "text" && more.length === 0 ? say(block.children).join("") : "";
}
