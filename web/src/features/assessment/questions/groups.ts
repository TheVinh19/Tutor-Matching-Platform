import type { ExamLayout, ExamSection, Stimulus } from "@/types/api";

type Placed = { sectionId: string | null; stimulusId: string | null };
/** Questions that stand together: with the text they share, or without one. */
export type Group<T> = { stimulus: Stimulus | null; items: T[] };

/** The questions by section, in their order. One that names no section of the layout belongs to the first. */
export function grouped<T extends Placed>({ sections, stimuli }: ExamLayout, items: T[]): { section: ExamSection; items: T[]; groups: Group<T>[] }[] {
  const placeOf = (item: T) => Math.max(0, sections.findIndex((s) => s.id === item.sectionId));
  return sections.map((section, i) => {
    const here = items.filter((item) => placeOf(item) === i);
    const groups: Group<T>[] = [];
    for (const item of here) {
      const stimulus = stimuli.find((s) => s.id === item.stimulusId) ?? null;
      const last = groups.at(-1);
      if (last && last.stimulus?.id === stimulus?.id) last.items.push(item);
      else groups.push({ stimulus, items: [item] });
    }
    return { section, items: here, groups };
  });
}

/** Whether the exam has more to show than one nameless list of questions. */
export const divided = ({ sections }: ExamLayout) => sections.length > 1 || !!sections[0]?.title || !!sections[0]?.instructions;

/** "Phần 1", or "Phần 1: Trắc nghiệm". */
export const sectionName = ({ title }: Pick<ExamSection, "title">, index: number) => `Phần ${index + 1}${title ? `: ${title}` : ""}`;
