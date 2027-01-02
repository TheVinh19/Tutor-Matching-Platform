import type { DraftQuestion, ExamLayout } from "@/types/api";

type Worth = Pick<DraftQuestion, "id" | "sectionId" | "maxPoints">;

/** Points as they are typed, more than 0 and not more than 100 with two decimals at most; else null. */
export function readPoints(text: string): number | null {
  const points = /^\d{1,3}([.,]\d{1,2})?$/.test(text.trim()) ? Number(text.trim().replace(",", ".")) : 0;
  return points > 0 && points <= 100 ? points : null;
}

/** What every question is worth, as the server counts it (Points.max): its own points, or an equal share of what its section has left. */
export function pointsOf({ sections }: ExamLayout, questions: Worth[]): Map<string, number> {
  const places = questions.map((q) => Math.max(0, sections.findIndex((s) => s.id === q.sectionId)));
  return new Map(questions.map((q, i) => {
    if (q.maxPoints !== null) return [q.id, q.maxPoints];
    const here = questions.filter((_, n) => places[n] === places[i]);
    const own = here.reduce((sum, x) => sum + (x.maxPoints ?? 0), 0);
    return [q.id, Math.max(0, (sections[places[i]].points ?? 0) - own) / here.filter((x) => x.maxPoints === null).length];
  }));
}
