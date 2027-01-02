"use client";
import { useState } from "react";
import { History, Pencil, Plus } from "lucide-react";
import { Button } from "@/components/ui/button";
import { RichText } from "@/components/rich-text";
import { DIFFICULTY_LABEL, QUESTION_TYPE } from "@/config/labels";
import { useCatalog } from "@/features/tutors/catalog";
import { QuestionText } from "../composer/question-text";
import { QuestionDialog } from "./question-editor";
import { QuestionHistory } from "./question-history";
import { Shelf } from "./shelf";
import type { OwnQuestion } from "@/types/api";

const PATH = "/v1/assessments/questions";
const ENOUGH = 5; // a share of fewer answers says nothing about the question

/** How often it was given, and how often it was right once enough learners answered it. */
const record = (q: OwnQuestion) => (q.exams === 0 ? "chưa giao lần nào"
  : [`giao ${q.exams} bài`, q.attempts >= ENOUGH ? `đúng ${Math.round((q.right / q.attempts) * 100)}% trên ${q.attempts} lượt` : q.attempts > 0 && `${q.attempts} lượt làm`].filter(Boolean).join(", "));
const nameOf = (q: OwnQuestion) => `câu “${q.content.slice(0, 40)}${q.content.length > 40 ? "…" : ""}”`;

/** Tab "Câu hỏi của tôi" of /tutor/exams. */
export function QuestionLibrary() {
  const { subject, level } = useCatalog();
  const [editing, setEditing] = useState<{ question: OwnQuestion | null; folder: string | null; done: (words: string) => Promise<void> } | null>(null);
  const [history, setHistory] = useState<{ question: OwnQuestion; done: () => Promise<void> } | null>(null);
  const [open, setOpen] = useState<string | null>(null);
  return (
    <>
      <p className="mb-4 text-sm text-muted-foreground">Câu riêng dùng được ngay trong đề của bạn, không vào ngân hàng chung. Trong đề đang soạn, chọn câu rồi bấm “Lưu vào kho” để giữ lại câu hay.</p>
      <Shelf<OwnQuestion> path={PATH} list={`${PATH}/mine`} what="câu hỏi" name={nameOf} empty="Bạn chưa có câu hỏi riêng nào." purged="Đề đang soạn và bài đã giao vẫn giữ câu này."
        tools={(folder, done) => <Button onClick={() => setEditing({ question: null, folder, done })}><Plus aria-hidden /> Thêm câu hỏi</Button>}>
        {(q, { folder, menu, star, reload, say }) => {
          const done = async (words: string) => { await reload(); say(words); };
          return (
            <div className="flex flex-wrap items-start gap-2">
              <div className="grid min-w-0 flex-1 basis-64 gap-1">
                <span className="text-xs text-muted-foreground">{[QUESTION_TYPE[q.type], `${subject(q.subjectCode)} ${level(q.levelCode)}`, q.topic, DIFFICULTY_LABEL[q.difficulty], record(q)].join(" · ")}</span>
                {open === q.id ? (
                  <>
                    {q.passage && <RichText text={q.passage} format={q.passageFormat} className="rounded-lg bg-muted px-3 py-2" />}
                    <QuestionText q={q} answers />
                  </>
                ) : <RichText text={q.content} format={q.body.format} className="line-clamp-2" />}
                <button type="button" aria-expanded={open === q.id} className="max-md:tap w-fit text-primary hover:underline" onClick={() => setOpen(open === q.id ? null : q.id)}>{open === q.id ? "Thu gọn" : "Xem cả câu"}</button>
              </div>
              <span className="flex items-center">
                {star}
                {menu([
                  { label: "Sửa", icon: Pencil, run: () => setEditing({ question: q, folder, done }) },
                  { label: "Lịch sử", icon: History, run: () => setHistory({ question: q, done: () => done("Đã lấy lại bản cũ") }) },
                ])}
              </span>
            </div>
          );
        }}
      </Shelf>
      <QuestionDialog open={!!editing} question={editing?.question ?? null} folder={editing?.folder ?? null} onClose={() => setEditing(null)} onSaved={async () => editing?.done(editing.question ? "Đã lưu câu hỏi" : "Đã thêm câu hỏi")} />
      <QuestionHistory question={history?.question ?? null} onClose={() => setHistory(null)} onRestored={async () => history?.done()} />
    </>
  );
}
