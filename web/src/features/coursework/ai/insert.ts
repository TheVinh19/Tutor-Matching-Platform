import type { LessonPlan, MaterialDraft, MaterialQuestion } from "@/types/api";
import type { ContentForm } from "../homework/homework-form";

/** One part of a draft that goes into the template on its own. */
export type Piece =
  | { type: "activity"; name: string; minutes: number; content: string; method: string }
  | { type: "goals"; goals: string[] }
  | { type: "text"; text: string }
  | { type: "preparation" | "examples" | "practice" | "answers"; text: string }
  | { type: "question"; question: MaterialQuestion };

export const PIECE_LABEL: Record<Piece["type"], string> = {
  activity: "Hoạt động", goals: "Mục tiêu", preparation: "Chuẩn bị", examples: "Ví dụ", practice: "Bài luyện", answers: "Đáp án", text: "Nội dung", question: "Câu hỏi",
};
const MAX = { preparation: 2000, examples: 8000, practice: 8000, answers: 8000 };

export function piecesOf(d: MaterialDraft): Piece[] {
  const text = (type: "preparation" | "examples" | "practice" | "answers" | "text", value: string): Piece[] => (value ? [{ type, text: value }] : []);
  return [
    ...text("text", d.text), ...(d.goals.length ? [{ type: "goals" as const, goals: d.goals }] : []), ...text("preparation", d.preparation),
    ...d.parts.map((p) => ({ type: "activity" as const, ...p })), ...text("examples", d.examples), ...text("practice", d.practice), ...text("answers", d.answers),
    ...d.questions.map((question) => ({ type: "question" as const, question })),
  ];
}

/** A question as plain text, without its answer. */
const asked = (q: MaterialQuestion) => [q.content, ...q.options.map((o, i) => `${"ABCDEF"[i]}. ${o}`)].join("\n");
const solved = (q: MaterialQuestion) => [q.correct && `Đáp án ${q.correct}.`, q.explanation].filter(Boolean).join(" ");

/** What the tutor sees of a piece. */
export const pieceText = (p: Piece): string =>
  p.type === "activity" ? [p.content, p.method && `Cách dạy: ${p.method}`].filter(Boolean).join("\n\n") : p.type === "goals" ? p.goals.join("\n") : p.type === "question" ? `${asked(p.question)}\n\nLời giải: ${solved(p.question)}` : p.text;

/**
 * What AI is given to write a piece again, without what the learner must not read: the result is plain text, which goes where learners see it.
 * null: the whole piece is for the tutor only.
 */
export const rewriteSource = (p: Piece): string | null =>
  p.type === "answers" || p.type === "preparation" ? null : p.type === "activity" ? p.content : p.type === "question" ? asked(p.question) : pieceText(p);

const join = (old: string, more: string) => (old.trim() ? `${old.trimEnd()}\n\n${more}` : more);

/** The plan with the piece added after what is there; null when there is no room for it. Nothing the tutor wrote is changed. */
export function intoLesson(plan: LessonPlan, p: Piece, id: string): LessonPlan | null {
  switch (p.type) {
    case "goals": return plan.goals.length + p.goals.length > 10 ? null : { ...plan, goals: [...plan.goals.filter((g) => g.trim()), ...p.goals] };
    case "activity": case "text": {
      if (plan.activities.length >= 30) return null;
      const { name, minutes, content, method } = p.type === "text" ? { name: "Nội dung AI viết", minutes: 0, content: p.text, method: "" } : p;
      return { ...plan, activities: [...plan.activities, { id, name, minutes, content, method, itemIds: [] }] };
    }
    case "question": {
      const practice = join(plan.practice, asked(p.question));
      const answers = join(plan.answers, solved(p.question));
      return practice.length > MAX.practice || answers.length > MAX.answers ? null : { ...plan, practice, answers };
    }
    default: {
      const text = join(plan[p.type], p.text);
      return text.length > MAX[p.type] ? null : { ...plan, [p.type]: text };
    }
  }
}

/** The same for homework: questions stay questions, with the solution apart, and everything else goes into the instructions. */
export function intoHomework(f: ContentForm, p: Piece, id: string): ContentForm | null {
  if (p.type === "question") {
    const q = p.question;
    return f.questions.length >= 50 ? null : { ...f, questions: [...f.questions, { id, type: q.type, content: q.content, options: q.options, correct: q.correct, explanation: q.explanation, points: "", bankId: null }] };
  }
  const answers = p.type === "answers";
  const text = join(answers ? f.solution : f.instructions, p.type === "activity" ? p.content : pieceText(p));
  return text.length > 8000 ? null : answers ? { ...f, solution: text } : { ...f, instructions: text };
}
