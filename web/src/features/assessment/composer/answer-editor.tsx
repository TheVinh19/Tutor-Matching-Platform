"use client";
import { useId, useState } from "react";
import { Plus, X } from "lucide-react";
import { RichEditor } from "@/components/rich-editor";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { NativeSelect } from "@/components/common";
import { MARK_RULE } from "@/config/labels";
import { fmtScore } from "@/lib/api";
import { LETTERS, readNumber, said, stated, toggled } from "@/features/assessment/questions/answer-code";
import { cn } from "@/lib/utils";
import { MAX_OPTIONS, richBody, withOptions } from "./body";
import { Preview } from "./text-preview";
import type { AcceptedAnswer, DraftQuestion, MarkRule, QuestionBody } from "@/types/api";

/** typing names the field that is being typed in. */
type Change = (body: QuestionBody, typing?: string) => void;

/** What makes an answer right, for every type of question. */
export function AnswerEditor({ q: { type, body, maxPoints }, onChange }: { q: Pick<DraftQuestion, "type" | "body" | "maxPoints">; onChange: Change }) {
  switch (type) {
    case "SHORT_ANSWER": return <Accepted body={body} onChange={onChange} />;
    case "ESSAY": return <Rubric body={body} maxPoints={maxPoints} onChange={onChange} />;
    default: return <Options type={type} body={body} onChange={onChange} />;
  }
}

function Options({ type, body, onChange }: { type: DraftQuestion["type"]; body: QuestionBody; onChange: Change }) {
  const id = useId();
  const { options, correct } = body;
  const statements = type === "TRUE_FALSE", several = type === "MULTI_SELECT";
  const least = statements ? 1 : 2;
  const rules: MarkRule[] = several ? ["ALL_OR_NOTHING", "PARTIAL"] : options.length === 4 ? ["STEPS", "EQUAL"] : ["EQUAL"];
  return (
    <fieldset className="grid gap-2">
      <legend className="mb-1.5 font-medium">{statements ? "Các ý (chọn đúng hay sai cho từng ý)" : several ? "Phương án (đánh dấu mọi phương án đúng)" : "Phương án (chọn phương án đúng)"}</legend>
      {options.map((o, i) => (
        <div key={i} data-option={LETTERS[i]} className="grid gap-1.5">
          <div className="flex flex-wrap items-center gap-2">
            {!statements && <input type={several ? "checkbox" : "radio"} name={`${id}-correct`} className="size-4 shrink-0" aria-label={`${LETTERS[i]} là đáp án đúng`} checked={!!correct?.includes(o.id)}
              onChange={() => onChange({ ...body, correct: several ? toggled(correct, o.id) : o.id })} />}
            <span className="w-4 font-medium" aria-hidden>{LETTERS[i]}</span>
            <RichEditor line className="min-w-60 flex-1" maxLength={4000} label={`${statements ? "Ý" : "Phương án"} ${LETTERS[i]}`} value={o.text} format={body.format}
              onChange={(text, rich) => { const now = rich ? richBody(body) : body; onChange({ ...now, options: now.options.map((old, j) => (j === i ? { ...old, text } : old)) }, `option${i}`); }} />
            {statements && (
              <span role="radiogroup" aria-label={`Ý ${LETTERS[i]}`} className="flex gap-3">
                {[true, false].map((yes) => (
                  <label key={String(yes)} className="flex min-h-9 items-center gap-1.5">
                    <input type="radio" name={`${id}-${i}`} className="size-4" checked={said(correct, o.id) === yes} onChange={() => onChange({ ...body, correct: stated(correct, o.id, yes) })} /> {yes ? "Đúng" : "Sai"}
                  </label>
                ))}
              </span>
            )}
            <Button size="icon-lg" variant="ghost" disabled={options.length <= least} aria-label={`Bỏ ${statements ? "ý" : "phương án"} ${LETTERS[i]}`}
              onClick={() => onChange(withOptions(body, type, options.filter((_, j) => j !== i)))}><X aria-hidden /></Button>
          </div>
          <Preview text={o.text} format={body.format} className="ml-12 py-1" />
        </div>
      ))}
      <div className="flex flex-wrap items-center gap-x-4 gap-y-2">
        <Button variant="outline" size="sm" disabled={options.length >= MAX_OPTIONS} onClick={() => onChange(withOptions(body, type, [...options, { id: "", text: "" }]))}><Plus aria-hidden /> Thêm {statements ? "ý" : "phương án"}</Button>
        {!statements && (
          <label className="flex min-h-9 items-center gap-2">
            <input type="checkbox" className="size-4" checked={body.fixedOrder} onChange={(e) => onChange({ ...body, fixedOrder: e.target.checked })} /> Luôn giữ thứ tự phương án
          </label>
        )}
      </div>
      {type !== "MULTIPLE_CHOICE" && (
        <div className="grid gap-1.5">
          <Label htmlFor={`${id}-rule`}>Cách chấm</Label>
          <NativeSelect id={`${id}-rule`} value={body.rule && rules.includes(body.rule) ? body.rule : rules[0]} onChange={(e) => onChange({ ...body, rule: e.target.value as MarkRule })}>
            {rules.map((r) => <option key={r} value={r}>{MARK_RULE[r][0].toUpperCase() + MARK_RULE[r].slice(1)}</option>)}
          </NativeSelect>
        </div>
      )}
    </fieldset>
  );
}

const ONE: AcceptedAnswer = { kind: "NUMBER", value: "", tolerance: null, matchCase: false, spaces: null };
function Accepted({ body, onChange }: { body: QuestionBody; onChange: Change }) {
  const { accepted } = body;
  const set = (i: number, patch: Partial<AcceptedAnswer>, typing?: string) => onChange({ ...body, accepted: accepted.map((a, j) => (j === i ? { ...a, ...patch } : a)) }, typing && `${typing}${i}`);
  return (
    <fieldset className="grid gap-3">
      <legend className="mb-1.5 font-medium">Đáp án được chấp nhận</legend>
      {accepted.map((a, i) => {
        const number = a.kind === "NUMBER";
        const read = number && a.value.trim() ? readNumber(a.value) : undefined;
        return (
          <div key={i} className="grid gap-2 rounded-lg border p-3">
            <div className="flex flex-wrap items-center gap-2">
              <NativeSelect className="w-auto" aria-label={`Kiểu của đáp án ${i + 1}`} value={a.kind} onChange={(e) => set(i, { kind: e.target.value as AcceptedAnswer["kind"], tolerance: null })}>
                <option value="NUMBER">Số</option>
                <option value="TEXT">Chữ</option>
              </NativeSelect>
              <Input className="min-w-40 flex-1" maxLength={200} aria-label={`Đáp án ${i + 1}`} value={a.value} onChange={(e) => set(i, { value: e.target.value }, "accepted")} />
              <Button size="icon-lg" variant="ghost" aria-label={`Bỏ đáp án ${i + 1}`} onClick={() => onChange({ ...body, accepted: accepted.filter((_, j) => j !== i) })}><X aria-hidden /></Button>
            </div>
            {number ? (
              <>
                {read !== undefined && <p className={cn("text-xs", read === null ? "text-destructive" : "text-muted-foreground")}>{read === null ? "Chưa đọc được thành số." : `Hệ thống hiểu là ${read}. Học sinh viết cách khác cùng giá trị vẫn đúng.`}</p>}
                <Tolerance key={a.kind} index={i} value={a.tolerance} onChange={(tolerance) => set(i, { tolerance }, "tolerance")} />
              </>
            ) : (
              <div className="flex flex-wrap items-center gap-x-4 gap-y-2">
                <label className="flex min-h-9 items-center gap-2"><input type="checkbox" className="size-4" checked={a.matchCase} onChange={(e) => set(i, { matchCase: e.target.checked })} /> Phân biệt chữ hoa, chữ thường</label>
                <label className="flex min-h-9 items-center gap-2"><input type="checkbox" className="size-4" checked={a.spaces === "IGNORE"} onChange={(e) => set(i, { spaces: e.target.checked ? "IGNORE" : null })} /> Bỏ qua khoảng trắng</label>
              </div>
            )}
          </div>
        );
      })}
      <Button variant="outline" size="sm" className="w-fit" disabled={accepted.length >= 10} onClick={() => onChange({ ...body, accepted: [...accepted, { ...ONE, kind: accepted.at(-1)?.kind ?? "NUMBER" }] })}><Plus aria-hidden /> Thêm đáp án</Button>
    </fieldset>
  );
}

/** What is no number stays in the field and is not sent. */
function Tolerance({ index, value, onChange }: { index: number; value: string | null; onChange: (value: string | null) => void }) {
  const [text, setText] = useState(value ?? "");
  const fine = (t: string) => t.trim() === "" || (readNumber(t) !== null && !t.trim().startsWith("-"));
  const shown = !fine(text) || (text.trim() || null) === value ? text : value ?? "";
  return (
    <label className="flex flex-wrap items-center gap-2">
      Sai số cho phép
      <Input className="w-28" inputMode="decimal" maxLength={40} placeholder="0" aria-label={`Sai số cho phép của đáp án ${index + 1}`} aria-invalid={!fine(text)} value={shown}
        onChange={(e) => { setText(e.target.value); if (fine(e.target.value)) onChange(e.target.value.trim() || null); }} />
    </label>
  );
}

function Rubric({ body, maxPoints, onChange }: { body: QuestionBody; maxPoints: number | null; onChange: Change }) {
  const { rubric } = body;
  const sum = Math.round(rubric.reduce((all, c) => all + c.points, 0) * 100) / 100;
  const set = (i: number, patch: Partial<QuestionBody["rubric"][number]>, typing?: string) => onChange({ ...body, rubric: rubric.map((c, j) => (j === i ? { ...c, ...patch } : c)) }, typing && `${typing}${i}`);
  const next = String(Math.max(0, ...rubric.map((c) => Number(c.id) || 0)) + 1);
  return (
    <fieldset className="grid gap-2">
      <legend className="mb-1.5 font-medium">Tiêu chí chấm (tùy chọn, học sinh không thấy khi làm bài)</legend>
      {rubric.map((c, i) => (
        <div key={c.id} className="flex flex-wrap items-center gap-2">
          <NameField index={i} value={c.name} onChange={(name) => set(i, { name }, "criterion")} />
          <Input type="number" className="w-24" min={0.25} max={100} step="0.25" aria-label={`Điểm của tiêu chí ${i + 1}`} value={c.points} onChange={(e) => { const points = Number(e.target.value); if (points > 0 && points <= 100) set(i, { points }, "criterionPoints"); }} />
          <Button size="icon-lg" variant="ghost" aria-label={`Bỏ tiêu chí ${i + 1}`} onClick={() => onChange({ ...body, rubric: rubric.filter((_, j) => j !== i) })}><X aria-hidden /></Button>
        </div>
      ))}
      <div className="flex flex-wrap items-center gap-3">
        <Button variant="outline" size="sm" disabled={rubric.length >= 10} onClick={() => onChange({ ...body, rubric: [...rubric, { id: next, name: `Tiêu chí ${next}`, points: Math.max(0.25, Math.round(((maxPoints ?? 0) - sum) * 100) / 100) }] })}><Plus aria-hidden /> Thêm tiêu chí</Button>
        {rubric.length > 0 && <span className={cn(maxPoints !== null && sum !== maxPoints ? "text-destructive" : "text-muted-foreground")}>Tổng {fmtScore(sum)}{maxPoints !== null && `/${fmtScore(maxPoints)}`} điểm</span>}
      </div>
    </fieldset>
  );
}

/** A criterion without a name is not sent, so the field may be empty for a moment. */
function NameField({ index, value, onChange }: { index: number; value: string; onChange: (name: string) => void }) {
  const [empty, setEmpty] = useState(false);
  return (
    <Input className="min-w-40 flex-1" maxLength={200} aria-label={`Tên tiêu chí ${index + 1}`} aria-invalid={empty} value={empty ? "" : value}
      onBlur={() => setEmpty(false)} onChange={(e) => { const blank = e.target.value.trim() === ""; setEmpty(blank); if (!blank) onChange(e.target.value); }} />
  );
}
