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

/** What a question is called: on an exam taken on its pages by the number printed there. */
export const numberOf = (position: number, paper?: { no: number } | null) => paper?.no ?? position;

export type Place = { id: string } & Placed;
export const placeOf = ({ id, sectionId, stimulusId }: Place): Place => ({ id, sectionId, stimulusId });

/**
 * The order the server would keep (Layout.tidy): section by section, questions of one text next to each other. A section or a text that is gone is
 * left out of a place.
 */
export function tidy(layout: ExamLayout, places: Place[]): Place[] {
  const known = places.map((p) => {
    const text = layout.stimuli.find((s) => s.id === p.stimulusId);
    const section = layout.sections.find((s) => s.id === (text ? text.sectionId : p.sectionId)) ?? layout.sections[0];
    return { id: p.id, sectionId: section.id, stimulusId: text?.id ?? null };
  });
  return layout.sections.flatMap((s) => {
    const groups = Map.groupBy(known.filter((p) => p.sectionId === s.id), (p) => p.stimulusId ?? p.id);
    return [...groups.values()].flat();
  });
}

/** Where something can be dropped: beside a question, before a shared text, at the start or the end of a section. */
export type Target = { at: "before" | "after"; question: string } | { at: "before"; stimulus: string } | { at: "start" | "end"; section: number };

/** The places after one question went to the target. Beside a question it joins the text that question shares. */
export function placed(layout: ExamLayout, places: Place[], id: string, target: Target): Place[] {
  const all = tidy(layout, places), rest = all.filter((p) => p.id !== id);
  if ("question" in target) {
    const i = rest.findIndex((p) => p.id === target.question);
    if (i < 0) return all;
    return tidy(layout, rest.toSpliced(i + (target.at === "after" ? 1 : 0), 0, { ...rest[i], id }));
  }
  if ("stimulus" in target) {
    const i = rest.findIndex((p) => p.stimulusId === target.stimulus);
    if (i < 0) return all;
    return tidy(layout, rest.toSpliced(i, 0, { id, sectionId: rest[i].sectionId, stimulusId: null }));
  }
  const sectionId = layout.sections[target.section].id, here = (p: Place) => p.sectionId === sectionId;
  const at = target.at === "start" ? rest.findIndex(here) : rest.findLastIndex(here) + 1;
  const moved = { id, sectionId, stimulusId: null };
  return tidy(layout, target.at === "start" && at >= 0 ? rest.toSpliced(at, 0, moved) : at > 0 ? rest.toSpliced(at, 0, moved) : [...rest, moved]);
}

/**
 * One step up or down. A question of a shared text moves among the questions of that text and leaves it at its end; any other passes a shared text
 * as a whole, and goes on into the next section. Null at the ends of the exam.
 */
export function stepped(layout: ExamLayout, places: Place[], id: string, by: 1 | -1): Place[] | null {
  const all = tidy(layout, places), i = all.findIndex((p) => p.id === id), me = all[i], next = all[i + by];
  if (me.stimulusId && next?.stimulusId === me.stimulusId) return placed(layout, all, id, { at: by > 0 ? "after" : "before", question: next.id });
  if (me.stimulusId) {
    const rest = all.filter((p) => p.id !== id), last = all.findLastIndex((p) => p.stimulusId === me.stimulusId);
    return tidy(layout, rest.toSpliced(by > 0 ? last : i, 0, { ...me, stimulusId: null }));
  }
  if (next && next.sectionId === me.sectionId) {
    if (!next.stimulusId) return placed(layout, all, id, { at: by > 0 ? "after" : "before", question: next.id });
    if (by < 0) return placed(layout, all, id, { at: "before", stimulus: next.stimulusId });
    const rest = all.filter((p) => p.id !== id);
    return tidy(layout, rest.toSpliced(rest.findLastIndex((p) => p.stimulusId === next.stimulusId) + 1, 0, me));
  }
  const section = layout.sections.findIndex((s) => s.id === me.sectionId) + by;
  return layout.sections[section] ? placed(layout, all, id, { at: by > 0 ? "start" : "end", section }) : null;
}
