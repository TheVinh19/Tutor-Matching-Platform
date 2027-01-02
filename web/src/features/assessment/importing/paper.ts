import { toOriginal, toShown, type Box, type Shape } from "./pages.ts";
import type { DraftQuestion } from "@/types/api";

/** Smaller than this, in parts of the page, nothing can be read in it. */
const LEAST = 0.01;

/** Where a place of the page is after the page was turned or cropped another way; null when it is cropped away. */
export function reshaped(before: Shape, after: Shape, box: Box): Box | null {
  const [x, y, w, h] = toShown(after, toOriginal(before, box)), at = (v: number) => Math.min(1, Math.max(0, v));
  const left = at(x), top = at(y), wide = at(x + w) - left, high = at(y + h) - top;
  return wide > LEAST && high > LEAST ? [left, top, wide, high] : null;
}

/** The questions to move when one goes to another page: on a later one, those after it in its part cannot stay on an earlier page. */
export function followed(questions: (Pick<DraftQuestion, "id" | "sectionId"> & { body: Pick<DraftQuestion["body"], "paper"> })[], id: string, page: number): string[] {
  const at = questions.findIndex((q) => q.id === id), part = questions[at].sectionId;
  return [id, ...questions.slice(at + 1).filter((q) => q.sectionId === part && q.body.paper!.page < page).map((q) => q.id)];
}
