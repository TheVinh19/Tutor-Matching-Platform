import type { LessonActivity, LessonPlan } from "@/types/api";

export const newActivity = (id: string): LessonActivity => ({ id, name: "", minutes: 15, content: "", method: "", itemIds: [] });

export const totalMinutes = (plan: Pick<LessonPlan, "activities">) => plan.activities.reduce((sum, a) => sum + a.minutes, 0);

/** How the activities fill the lesson. Too long is only said, never refused: the tutor may know better. */
export function timeText(used: number, minutes: number): { text: string; over: boolean } {
  return used > minutes ? { text: `${used}/${minutes} phút, dài hơn buổi học ${used - minutes} phút`, over: true } : { text: `${used}/${minutes} phút`, over: false };
}

/** The list with one entry put at another place; out of range changes nothing. */
export function moved<T>(list: readonly T[], from: number, to: number): T[] {
  const next = [...list];
  if (to < 0 || to >= list.length) return next;
  next.splice(to, 0, ...next.splice(from, 1));
  return next;
}

/** A saved plan with its fields in the order the form writes them: the database gives them back in an order of its own, and forms are compared as text. */
export const planForm = (p: LessonPlan): LessonPlan => ({
  goals: p.goals, preparation: p.preparation, activities: p.activities.map((a) => ({ id: a.id, name: a.name, minutes: a.minutes, content: a.content, method: a.method, itemIds: a.itemIds })),
  examples: p.examples, practice: p.practice, homeworkItemId: p.homeworkItemId, answers: p.answers, privateNotes: p.privateNotes, attachments: p.attachments,
});

/** What to send: without the empty goals that are still being typed. */
export const cleaned = (plan: LessonPlan): LessonPlan => ({ ...plan, goals: plan.goals.map((g) => g.trim()).filter(Boolean), activities: plan.activities.map((a) => ({ ...a, name: a.name.trim() })) });

/** What is wrong with a plan before it is sent, "" when nothing. */
export const planError = (plan: LessonPlan) => {
  const at = plan.activities.findIndex((a) => !a.name.trim());
  return at >= 0 ? `Hoạt động ${at + 1} chưa có tên` : plan.activities.some((a) => !Number.isInteger(a.minutes) || a.minutes < 0 || a.minutes > 600) ? "Số phút phải từ 0 đến 600" : "";
};

/** The activities of the plan that were not taught, for the next lesson. */
export const leftOver = (plan: LessonPlan, taught: readonly string[]) => plan.activities.filter((a) => !taught.includes(a.id));
