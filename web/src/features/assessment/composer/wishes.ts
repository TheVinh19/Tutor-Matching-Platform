import type { AiPlan, Draft, DraftConfig, Topic } from "@/types/api";

/** The form for new questions, as typed. weights holds the chosen topics; the larger the number, the more questions. */
export type Wish = { count: string; minutes: string; easy: string; medium: string; hard: string; weights: Record<string, string>; note: string };

const weights = (topics: DraftConfig["topics"]) => Object.fromEntries((topics ?? []).map((t) => [t.topicId, String(t.weight)]));

/** topics: the ones in use. One that was hidden since it was chosen is left out, or the tutor could not see what is wrong. */
export const fromDraft = ({ config, durationMinutes }: Pick<Draft, "config" | "durationMinutes">, topics: Topic[]): Wish => ({
  count: String(config.questionCount ?? 20), minutes: String(durationMinutes),
  easy: String(config.easy ?? 30), medium: String(config.medium ?? 50), hard: String(config.hard ?? 20),
  weights: weights((config.topics ?? []).filter((t) => topics.some((x) => x.id === t.topicId))), note: config.note ?? "",
});

/** What the tutor's sentence says; what it leaves open is left out. */
export const fromPlan = ({ config, durationMinutes }: AiPlan): Partial<Wish> => ({
  ...(config.questionCount !== null && { count: String(config.questionCount) }),
  ...(durationMinutes !== null && { minutes: String(durationMinutes) }),
  ...(config.easy !== null && { easy: String(config.easy), medium: String(config.medium), hard: String(config.hard) }),
  ...(config.topics?.length && { weights: weights(config.topics) }),
  ...(config.note && { note: config.note }),
});

export const toConfig = (w: Wish): DraftConfig => ({
  questionCount: Number(w.count), easy: Number(w.easy), medium: Number(w.medium), hard: Number(w.hard),
  topics: Object.entries(w.weights).map(([topicId, weight]) => ({ topicId, weight: Number(weight) })), note: w.note.trim() || null,
});

/** What must still be put right; null when the form can be sent. */
export function problem(w: Wish): string | null {
  const mix = Number(w.easy) + Number(w.medium) + Number(w.hard);
  if (mix !== 100) return `Dễ, trung bình và khó phải cộng lại bằng 100%, hiện là ${mix}%.`;
  return Object.keys(w.weights).length === 0 ? "Chọn ít nhất một chủ đề." : null;
}
