import type { ReportDraft, ReportSection } from "@/types/api";

export type ReportTexts = Partial<Record<ReportSection, string>>;

/** The text of AI as the tutor would type it, one line for each remark. */
export function textsOf(draft: ReportDraft): ReportTexts {
  const lines = (items: string[]) => items.map((t) => `- ${t}`).join("\n");
  return {
    SUMMARY: draft.summary,
    STRENGTHS: lines(draft.strengths.map((f) => `${f.topic}: ${withoutTopic(f)}`)),
    WEAKNESSES: lines(draft.weaknesses.map((f) => `${f.topic}: ${withoutTopic(f)}`)),
    ADVICE: lines(draft.advice),
  };
}

/** A remark that already starts with its topic does not name it twice. */
function withoutTopic({ topic, text }: { topic: string; text: string }) {
  const start = text.replace(/^\[Mock] /, "");
  return start.startsWith(`${topic}:`) ? text.replace(`${topic}: `, "") : text;
}

/** AI's text into the empty sections; what the tutor wrote stays. */
export function filled(mine: ReportTexts, draft: ReportDraft): ReportTexts {
  const all = { ...mine };
  for (const [section, text] of Object.entries(textsOf(draft)) as [ReportSection, string][]) if (!all[section]?.trim() && text) all[section] = text;
  return all;
}

/** What a report still needs before it can be published; null when it is ready. */
export function publishProblem(texts: ReportTexts, sections: ReportSection[]): string | null {
  return sections.some((s) => texts[s]?.trim()) ? null : "Viết nhận xét cho ít nhất một mục được chia sẻ.";
}
