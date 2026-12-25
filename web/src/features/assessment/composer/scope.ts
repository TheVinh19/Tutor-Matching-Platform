import type { AiAction, DraftQuestion } from "@/types/api";

const NUMBER = String.raw`(?:số\s+)?\d{1,2}(?![\d%])`;
const JOIN = String.raw`\s*(?:,|;|&|-|–|và|đến|tới)\s*`;
const LIST = new RegExp(String.raw`(?<!\p{L})câu\s+${NUMBER}(?:${JOIN}(?:câu\s+)?${NUMBER})*`, "giu");

/** The question numbers a sentence names: "câu 3, 7 và 12", "từ câu 3 đến câu 6". A count such as "thêm 5 câu" names none. */
export function numbersIn(text: string): number[] {
  const found = new Set<number>();
  for (const [list] of text.normalize("NFC").matchAll(LIST)) {
    let last = 0;
    for (const [, join, digits] of list.matchAll(/(\D*)(\d+)/g)) {
      const number = Number(digits);
      const from = /đến|tới|[-–]/i.test(join) ? last : number;
      for (let n = Math.min(from, number); n <= Math.max(from, number); n++) found.add(n);
      last = number;
    }
  }
  return [...found].sort((a, b) => a - b);
}

export type Scope = { by: "CHOSEN" | "NAMED" | "NONE"; questions: DraftQuestion[]; free: DraftQuestion[]; locked: DraftQuestion[] };

/** What an edit may touch: the chosen questions, otherwise those the sentence names. Locked ones are told apart and never sent. */
export function scopeOf(questions: DraftQuestion[], selected: string[], message: string): Scope {
  const chosen = questions.filter((q) => selected.includes(q.id));
  const numbers = numbersIn(message);
  const named = questions.filter((q) => numbers.includes(q.position));
  const some = chosen.length ? chosen : named;
  return {
    by: chosen.length ? "CHOSEN" : named.length ? "NAMED" : "NONE",
    questions: some,
    free: some.filter((q) => !q.locked),
    locked: some.filter((q) => q.locked),
  };
}

/** Their numbers, three or more in a row as one: ["1–3", "5", "7", "8"]. */
export function runs(questions: DraftQuestion[]): string[] {
  const rows: number[][] = [];
  for (const { position } of questions) {
    const row = rows.at(-1);
    if (row && position === row.at(-1)! + 1) row.push(position);
    else rows.push([position]);
  }
  return rows.flatMap((r) => (r.length > 2 ? `${r[0]}–${r.at(-1)}` : r.map(String)));
}

/** "câu 1–3, 5, 7, 8" */
export const inWords = (questions: DraftQuestion[]) => `câu ${runs(questions).join(", ")}`;

/** What AI does, to go on a sentence: "AI đang …", "Sẽ …". what: "3 câu", "câu 1–3". */
export function doing(action: AiAction, what: string): string {
  switch (action) {
    case "GENERATE": return `soạn ${what}`;
    case "REPLACE": return `thay ${what} bằng câu mới`;
    case "ADJUST": return `sửa ${what} theo yêu cầu`;
    case "DISTRACTORS": return `viết lại ba phương án sai của ${what}`;
    case "EXPLANATION": return `viết lại lời giải của ${what}`;
    case "METADATA": return `chọn lại chủ đề và độ khó của ${what}`;
    case "REVIEW": return `đọc và nhận xét ${what}`;
  }
}
