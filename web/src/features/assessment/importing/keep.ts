import { enriched } from "../composer/body.ts";
import { plainToRich } from "../../../lib/rich.ts";
import { FIGURE } from "./pdf-blocks.ts";
import type { DraftQuestion } from "@/types/api";

type Texts = Pick<DraftQuestion, "content" | "explanation" | "body">;

/** The question with a picture where the import left a place for one, else at the end of its text. */
export function withPicture(q: Texts, fileId: string, name: string): Partial<Texts> {
  const now: Texts = { content: q.content, explanation: q.explanation, body: q.body, ...enriched(q) }, piece = `![${name}](file:${fileId})`;
  if (now.content.includes(FIGURE)) return { ...now, content: now.content.replace(FIGURE, piece) };
  const i = now.body.options.findIndex((o) => o.text.includes(FIGURE));
  if (i >= 0) return { ...now, body: { ...now.body, options: now.body.options.with(i, { ...now.body.options[i], text: now.body.options[i].text.replace(FIGURE, piece) }) } };
  if (now.explanation.includes(FIGURE)) return { ...now, explanation: now.explanation.replace(FIGURE, piece) };
  return { ...now, content: `${now.content}\n\n${piece}`.trim() };
}

export const withText = (q: Texts, text: string) => ({ content: `${q.content}\n${q.body.format === "RICH" ? plainToRich(text) : text}`.trim() });
