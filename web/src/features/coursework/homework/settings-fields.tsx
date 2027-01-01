"use client";
import { Field, NativeSelect } from "@/components/common";
import { Input } from "@/components/ui/input";
import { SOLUTION_POLICY } from "@/config/labels";
import { appNow, toInputTime } from "@/lib/app-time";
import type { AnswerMode, DueMode, SolutionPolicy } from "@/types/api";
import type { DueForm, SettingsForm } from "./homework-form";

const CHECK = "mt-0.5 size-4 shrink-0 accent-primary";

/** The deadline and what happens after it. */
export function DueFields({ value: f, onChange }: { value: DueForm; onChange: (patch: Partial<DueForm>) => void }) {
  const from = toInputTime(new Date(appNow()).toISOString());
  return (
    <div className="grid gap-4 text-sm">
      <div className="grid gap-4 sm:grid-cols-2">
        <Field label="Hạn nộp" hint={f.mode === "NEXT_SESSION" ? "Dời buổi thì hạn dời theo." : undefined}>
          <NativeSelect value={f.mode} onChange={(e) => onChange({ mode: e.target.value as DueMode })}><option value="NEXT_SESSION">Đến giờ buổi học kế tiếp</option><option value="FIXED">Ngày giờ cố định</option><option value="NONE">Không có hạn</option></NativeSelect>
        </Field>
        {f.mode === "FIXED" && <Field label="Ngày giờ"><Input type="datetime-local" min={from} value={f.at} onChange={(e) => onChange({ at: e.target.value })} /></Field>}
      </div>
      {f.mode !== "NONE" && (
        <div className="grid gap-4 sm:grid-cols-2">
          <label className="flex items-start gap-2"><input type="checkbox" className={CHECK} checked={f.late} onChange={(e) => onChange({ late: e.target.checked })} /><span>Vẫn nhận bài sau hạn<span className="block text-xs text-muted-foreground">Bài nộp sau hạn được ghi là nộp muộn.</span></span></label>
          {f.late && <Field label="Nhận bài muộn tới" optional hint="Bỏ trống thì nhận tới khi bạn đóng bài."><Input type="datetime-local" min={f.at || from} value={f.lateUntil} onChange={(e) => onChange({ lateUntil: e.target.value })} /></Field>}
        </div>
      )}
    </div>
  );
}

export function SettingsFields({ value: f, onChange, mode }: { value: SettingsForm; onChange: (patch: Partial<SettingsForm>) => void; mode: AnswerMode }) {
  return (
    <div className="grid gap-4 text-sm">
      <DueFields value={f} onChange={onChange} />
      <div className="grid gap-4 sm:grid-cols-2">
        {mode !== "CONFIRM" && <Field label="Số lần nộp" hint="Lần nộp bài sửa theo yêu cầu của bạn không tính vào đây."><Input type="number" min={1} max={20} value={Number.isNaN(f.maxSubmissions) ? "" : f.maxSubmissions} onChange={(e) => onChange({ maxSubmissions: e.target.value === "" ? NaN : Number(e.target.value) })} /></Field>}
        <Field label="Mở đáp án" hint="Đáp án đã mở thì bài không nhận bài nộp nữa.">
          <NativeSelect value={f.mode === "NONE" && f.solution === "AFTER_DUE" ? "WITH_RESULT" : f.solution} onChange={(e) => onChange({ solution: e.target.value as SolutionPolicy })}>
            {Object.entries(SOLUTION_POLICY).filter(([v]) => v !== "AFTER_DUE" || f.mode !== "NONE").map(([v, l]) => <option key={v} value={v}>{l}</option>)}
          </NativeSelect>
        </Field>
      </div>
      {f.mode !== "NONE" && <label className="flex items-start gap-2"><input type="checkbox" className={CHECK} checked={f.remind} onChange={(e) => onChange({ remind: e.target.checked })} />Nhắc học sinh khi sắp hết hạn</label>}
    </div>
  );
}
