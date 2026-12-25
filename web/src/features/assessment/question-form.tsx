"use client";
import { useState } from "react";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { Textarea } from "@/components/ui/textarea";
import { ErrorBox, NativeSelect, useAction } from "@/components/common";
import { DIFFICULTY_LABEL } from "@/config/labels";
import { api } from "@/lib/api";
import { topicLabel, useTopics } from "@/features/assessment/topics";
import { useCatalog } from "@/features/tutors/catalog";
import type { Choice, Question } from "@/types/api";

const LETTERS: Choice[] = ["A", "B", "C", "D"];
const EMPTY = { subjectCode: "", levelCode: "", topicId: "", difficulty: 2, content: "", options: ["", "", "", ""], correct: "A" as Choice, explanation: "", source: "" };

/**
 * One multiple-choice question (P16): 4 options, topic, difficulty 1–3, explanation and source.
 * endpoint: `/v1/assessments/admin/questions` (shared bank) or `/v1/assessments/questions` (a tutor's own questions).
 */
export function QuestionForm({ endpoint, onSaved }: { endpoint: string; onSaved: (q: Question) => void }) {
  const { catalog } = useCatalog();
  const [f, setF] = useState(EMPTY);
  const { data: topics, error } = useTopics(f.subjectCode, f.levelCode);
  const act = useAction();
  const set = (patch: Partial<typeof EMPTY>) => setF({ ...f, ...patch });
  return (
    <form className="grid gap-3 text-sm" onSubmit={async (e) => {
      e.preventDefault();
      await act.run(async () => {
        const q = await api<Question>(endpoint, { method: "POST", body: { ...f, explanation: f.explanation || null, source: f.source || null } });
        // keep subject/level/topic for the next question of the same set
        setF({ ...EMPTY, subjectCode: f.subjectCode, levelCode: f.levelCode, topicId: f.topicId, difficulty: f.difficulty });
        onSaved(q);
      });
    }}>
      <div className="grid gap-3 sm:grid-cols-4">
        <div className="grid gap-1">
          <Label htmlFor="q-subject">Môn</Label>
          <NativeSelect id="q-subject" required value={f.subjectCode} onChange={(e) => set({ subjectCode: e.target.value, topicId: "" })}>
            <option value="">Chọn môn</option>
            {catalog?.subjects.map((s) => <option key={s.code} value={s.code}>{s.name}</option>)}
          </NativeSelect>
        </div>
        <div className="grid gap-1">
          <Label htmlFor="q-level">Cấp</Label>
          <NativeSelect id="q-level" required value={f.levelCode} onChange={(e) => set({ levelCode: e.target.value, topicId: "" })}>
            <option value="">Chọn cấp</option>
            {catalog?.levels.map((l) => <option key={l.code} value={l.code}>{l.name}</option>)}
          </NativeSelect>
        </div>
        <div className="grid gap-1">
          <Label htmlFor="q-topic">Chủ đề</Label>
          <NativeSelect id="q-topic" required disabled={!f.subjectCode || !f.levelCode || !topics} value={f.topicId} onChange={(e) => set({ topicId: e.target.value })}>
            <option value="">{f.subjectCode && f.levelCode ? "Chọn chủ đề" : "Chọn môn và cấp trước"}</option>
            {topics?.map((t) => <option key={t.id} value={t.id}>{topicLabel(t)}</option>)}
          </NativeSelect>
        </div>
        <div className="grid gap-1">
          <Label htmlFor="q-diff">Độ khó</Label>
          <NativeSelect id="q-diff" value={f.difficulty} onChange={(e) => set({ difficulty: Number(e.target.value) })}>
            {[1, 2, 3].map((d) => <option key={d} value={d}>{DIFFICULTY_LABEL[d]}</option>)}
          </NativeSelect>
        </div>
      </div>
      <div className="grid gap-1">
        <Label htmlFor="q-content">Nội dung câu hỏi</Label>
        <Textarea id="q-content" required minLength={5} maxLength={4000} value={f.content} onChange={(e) => set({ content: e.target.value })} />
      </div>
      <fieldset className="grid gap-2">
        <legend className="mb-1 font-medium">Đáp án (chọn đáp án đúng)</legend>
        {LETTERS.map((letter, i) => (
          <div key={letter} className="flex items-center gap-2">
            <input type="radio" name="q-correct" aria-label={`${letter} là đáp án đúng`} checked={f.correct === letter} onChange={() => set({ correct: letter })} />
            <span className="w-4 font-medium">{letter}</span>
            <Input required maxLength={1000} aria-label={`Đáp án ${letter}`} value={f.options[i]}
              onChange={(e) => set({ options: f.options.map((o, j) => (j === i ? e.target.value : o)) })} />
          </div>
        ))}
      </fieldset>
      <div className="grid gap-3 sm:grid-cols-2">
        <div className="grid gap-1">
          <Label htmlFor="q-expl">Lời giải thích (hiện cho học sinh sau khi nộp)</Label>
          <Textarea id="q-expl" maxLength={4000} value={f.explanation} onChange={(e) => set({ explanation: e.target.value })} />
        </div>
        <div className="grid gap-1">
          <Label htmlFor="q-source">Nguồn</Label>
          <Input id="q-source" maxLength={300} placeholder="VD: Tự soạn; Đề minh họa THPT 2025 - Bộ GD&ĐT" value={f.source} onChange={(e) => set({ source: e.target.value })} />
          <p className="text-xs text-muted-foreground">Không chép câu hỏi từ sách tham khảo hoặc trang luyện thi có bản quyền.</p>
        </div>
      </div>
      {topics?.length === 0 && <p className="text-sm text-muted-foreground">Môn và cấp này chưa có chủ đề nào. Quản trị viên thêm chủ đề ở trang Câu hỏi.</p>}
      <ErrorBox error={act.error ?? error} />
      <Button type="submit" className="w-fit" disabled={act.pending}>Lưu câu hỏi</Button>
    </form>
  );
}
