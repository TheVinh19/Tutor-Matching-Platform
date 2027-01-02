"use client";
import { useEffect, useRef, useState } from "react";
import { FolderOpen, LoaderCircle, Plus, RefreshCw, Sparkles } from "lucide-react";
import { ErrorBox, Field, NativeSelect, useAction } from "@/components/common";
import { MathText } from "@/components/math-text";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Textarea } from "@/components/ui/textarea";
import { AiClosed } from "@/features/ai/ai-closed";
import { AiConsentDialog, useAiStatus } from "@/features/ai/ai-consent";
import { blocked, usesLeft } from "@/features/ai/uses";
import { useLoad } from "@/hooks/use-load";
import { api, fmtDateTime } from "@/lib/api";
import type { HomeworkContent, LessonPlan, LibraryItem, MaterialKind, MaterialTask } from "@/types/api";
import { fileSrc } from "../files/files";
import { ItemPicker } from "../library/item-picker";
import { PIECE_LABEL, pieceText, piecesOf, rewriteSource, type Piece } from "./insert";
import { pdfText } from "./pdf-text";

const KINDS: Record<MaterialKind, string> = { LESSON: "Giáo án theo hoạt động", THEORY: "Lý thuyết và ví dụ", EXERCISES: "Bài tập kèm lời giải", SUMMARY: "Tóm tắt tài liệu", REWRITE: "Viết lại, đổi độ khó" };
const DIFFICULTY = ["Dễ", "Vừa", "Khó"];
const MAX_SOURCE = 20000;
const POLL_MS = 2000;
type Form = { kind: MaterialKind; topic: string; ability: string; goals: string; minutes: number; place: string; form: string; easy: number; medium: number; hard: number; extra: string; sourceText: string };

/** Of a template, only what a learner could see: never the private notes or the way of teaching. */
function textOf(i: LibraryItem): string {
  if (i.kind === "HOMEWORK") {
    const h = i.content as HomeworkContent;
    return [h.instructions, ...h.questions.map((q) => [q.content, ...q.options].join("\n"))].filter(Boolean).join("\n\n");
  }
  const p = i.content as LessonPlan;
  return [...p.activities.map((a) => `${a.name}\n${a.content}`), p.examples, p.practice].filter((t) => t.trim()).join("\n\n");
}

/**
 * AI writes a draft beside the template. Nothing gets into the template but what the tutor inserts, and that is saved like anything typed.
 * onInsert: false when there is no room. locked: the template is being saved.
 */
export function AiPanel({ item, subject, level, minutes = 90, locked, onInsert }: {
  item: LibraryItem; subject: string; level: string; minutes?: number; locked: boolean; onInsert: (piece: Piece) => boolean;
}) {
  const kinds: MaterialKind[] = item.kind === "LESSON" ? ["LESSON", "THEORY", "EXERCISES", "SUMMARY", "REWRITE"] : ["EXERCISES", "SUMMARY", "REWRITE"];
  const base = `/v1/coursework/library/items/${item.id}/ai`;
  const { data: status, error: statusError, reload: reloadStatus } = useAiStatus();
  const { data, error: loadError, reload } = useLoad<{ task: MaterialTask | null }>(base);
  const [form, setForm] = useState<Form>({ kind: kinds[0], topic: "", ability: "", goals: "", minutes, place: "ONLINE", form: "MIXED", easy: 2, medium: 2, hard: 1, extra: "", sourceText: "" });
  const [consent, setConsent] = useState(false);
  const [picking, setPicking] = useState(false);
  const [reading, setReading] = useState(false);
  const [note, setNote] = useState("");
  const [inserted, setInserted] = useState<string[]>([]);
  const top = useRef<HTMLDetailsElement>(null);
  const { pending, error, run } = useAction();
  const task = data?.task ?? null;
  const running = task?.status === "RUNNING";
  // The next look follows the answer to the last one, so a slow connection never piles requests up.
  useEffect(() => {
    if (!running) return;
    const timer = setTimeout(() => void reload(), POLL_MS);
    return () => clearTimeout(timer);
  }, [running, data, loadError, reload]);
  useEffect(() => { if (!running) void reloadStatus(); }, [running, reloadStatus]);

  const set = (patch: Partial<Form>) => setForm((f) => ({ ...f, ...patch }));
  const needsSource = form.kind === "SUMMARY" || form.kind === "REWRITE";
  const count = form.easy + form.medium + form.hard;
  const wrong = !subject || !level ? "Chọn môn và cấp ở trên trước" : needsSource && !form.sourceText.trim() ? "Dán hoặc lấy nội dung nguồn trước" : !needsSource && !form.topic.trim() && !form.sourceText.trim() ? "Nhập chủ đề"
    : form.kind === "LESSON" && !(form.minutes >= 15 && form.minutes <= 600) ? "Thời lượng phải từ 15 tới 600 phút" : form.kind === "EXERCISES" && !(count >= 1 && count <= 20) ? "Số câu phải từ 1 tới 20" : form.kind === "EXERCISES" && form.form === "MIXED" && count < 2 ? "Cần ít nhất 2 câu để có cả hai dạng" : "";
  const write = () => run(async () => {
    setNote("");
    const { kind, topic, ability, goals, extra, sourceText } = form;
    try {
      await api(base, { method: "POST", body: { clientRequestId: crypto.randomUUID(), kind, subjectCode: subject, levelCode: level, topic, ability, goals, extra, sourceText,
        ...(kind === "LESSON" && { minutes: form.minutes, place: form.place }), ...(kind === "EXERCISES" && { form: form.form, easy: form.easy, medium: form.medium, hard: form.hard }) } });
    } finally {
      await reload(); // after an error too: it may have started, here or in another tab
    }
  });
  const cancel = () => run(async () => { await api(`${base}/${task!.id}`, { method: "DELETE" }); await reload(); });
  const take = (text: string, from: string) => {
    if (!text.trim()) return setNote(`${from} không có chữ để đọc, có thể là ảnh chụp. Hãy gõ hoặc dán phần cần dùng.`);
    set({ sourceText: text.slice(0, MAX_SOURCE) });
    setNote(text.length > MAX_SOURCE ? `Chỉ lấy ${MAX_SOURCE.toLocaleString("vi-VN")} ký tự đầu của ${from}. Xem lại trước khi gửi.` : `Đã lấy chữ từ ${from}. Xem lại và xóa phần không cần trước khi gửi.`);
  };
  const fromPdf = async (name: string, load: () => Promise<ArrayBuffer>) => {
    setReading(true);
    try {
      take(await pdfText(await load(), MAX_SOURCE), name);
    } catch (e) {
      setNote(e instanceof Error ? `${name}: ${e.message}` : `Không đọc được ${name}`);
    } finally {
      setReading(false);
    }
  };
  const fromLibrary = (i: LibraryItem) => {
    if (i.content) return take(textOf(i), i.title);
    const file = i.version?.file;
    if (file?.mime !== "application/pdf") return setNote("Chỉ đọc được PDF có chữ, giáo án và bài tập mẫu. Với Word, PowerPoint và ảnh, hãy dán phần chữ cần dùng.");
    void fromPdf(i.title, async () => {
      const r = await fetch(fileSrc(file.id));
      if (!r.ok) throw new Error("không tải được tệp");
      return r.arrayBuffer();
    });
  };
  const draft = task?.status === "SUCCEEDED" ? task.result.draft : undefined;
  const pieces = draft ? piecesOf(draft) : [];
  const key = (i: number) => `${task?.id}:${i}`;
  const insert = (indexes: number[]) => {
    setNote("");
    for (const i of indexes) {
      if (!onInsert(pieces[i])) return setNote(`${PIECE_LABEL[pieces[i].type]} không chèn được vì mục đó đã đầy. Rút gọn rồi chèn lại.`);
      setInserted((now) => [...now, key(i)]);
    }
  };
  const again = (source: string) => { set({ kind: "REWRITE", sourceText: source.slice(0, MAX_SOURCE) }); setNote("Chỉ phần học sinh được xem được viết lại. Ghi điều muốn đổi vào ô Yêu cầu thêm rồi bấm Viết nháp."); top.current?.scrollIntoView({ block: "start" }); };
  const rest = pieces.flatMap((_, i) => (inserted.includes(key(i)) ? [] : [i]));
  const number = (label: string, name: "easy" | "medium" | "hard") => <Field label={label}><Input type="number" inputMode="numeric" min={0} max={20} value={form[name]} onChange={(e) => set({ [name]: Math.max(0, Math.round(Number(e.target.value))) })} /></Field>;
  return (
    <details ref={top} className="scroll-mt-16 rounded-xl border bg-white text-sm">
      <summary className="flex min-h-11 cursor-pointer items-center gap-2 px-4 py-3 font-semibold text-heading md:px-6"><Sparkles className="size-4 text-primary" aria-hidden /> Soạn nháp với AI{running && <Badge variant="info">Đang viết</Badge>}{!!draft && rest.length > 0 && <Badge variant="success">Có bản nháp</Badge>}</summary>
      <div className="grid grid-cols-[minmax(0,1fr)] gap-4 border-t px-4 py-4 md:px-6">
        {statusError && !status && <ErrorBox error={statusError} onRetry={() => void reloadStatus()} />}
        {status?.simulated && <p className="text-muted-foreground"><Badge variant="info" className="mr-1">Mô phỏng</Badge> Chưa nối AI thật. Kết quả là chữ mẫu, có [Mock] ở đầu.</p>}
        {status?.consentRequired && <div className="grid gap-2 rounded-lg border p-3"><p>Đọc và đồng ý điều khoản AI trước khi dùng lần đầu. Bạn vẫn tự soạn bình thường.</p><Button className="w-fit" onClick={() => setConsent(true)}>Đọc điều khoản</Button></div>}
        {status && !status.consentRequired && <AiClosed status={status} feature="MATERIAL">Bạn vẫn tự soạn và lưu như thường.</AiClosed>}
        {status && !status.consentRequired && !blocked(status, "MATERIAL") && (
          <fieldset disabled={pending || running} className="grid grid-cols-[minmax(0,1fr)] gap-4">
            <div className="grid gap-4 sm:grid-cols-2">
              <Field label="Cần AI viết"><NativeSelect value={form.kind} onChange={(e) => set({ kind: e.target.value as MaterialKind })}>{kinds.map((k) => <option key={k} value={k}>{KINDS[k]}</option>)}</NativeSelect></Field>
              <Field label="Chủ đề" optional={needsSource}><Input maxLength={200} placeholder="Ví dụ: Hằng đẳng thức đáng nhớ" value={form.topic} onChange={(e) => set({ topic: e.target.value })} /></Field>
              <Field label="Trình độ học sinh" optional><Input maxLength={200} placeholder="Ví dụ: lớp 8, nắm chắc nhân đa thức" value={form.ability} onChange={(e) => set({ ability: e.target.value })} /></Field>
              {!needsSource && <Field label="Mục tiêu" optional><Input maxLength={1000} value={form.goals} onChange={(e) => set({ goals: e.target.value })} /></Field>}
            </div>
            {form.kind === "LESSON" && <div className="grid gap-4 sm:grid-cols-2"><Field label="Số phút"><Input type="number" inputMode="numeric" min={15} max={600} value={form.minutes || ""} onChange={(e) => set({ minutes: Math.round(Number(e.target.value)) })} /></Field><Field label="Hình thức"><NativeSelect value={form.place} onChange={(e) => set({ place: e.target.value })}><option value="ONLINE">Online</option><option value="OFFLINE">Trực tiếp</option></NativeSelect></Field></div>}
            {form.kind === "EXERCISES" && <div className="grid grid-cols-3 gap-4 sm:grid-cols-[minmax(0,1fr)_6rem_6rem_6rem]"><div className="max-sm:col-span-3"><Field label="Dạng câu"><NativeSelect value={form.form} onChange={(e) => set({ form: e.target.value })}><option value="MIXED">Cả hai dạng</option><option value="MULTIPLE_CHOICE">Trắc nghiệm</option><option value="OPEN">Tự luận</option></NativeSelect></Field></div>{number("Câu dễ", "easy")}{number("Câu vừa", "medium")}{number("Câu khó", "hard")}</div>}
            <Field label="Yêu cầu thêm" optional><Input maxLength={500} placeholder={form.kind === "REWRITE" ? "Ví dụ: dễ hơn, thêm hai ví dụ thực tế" : ""} value={form.extra} onChange={(e) => set({ extra: e.target.value })} /></Field>
            <div className="grid gap-2">
              <Field label="Nội dung nguồn" optional={!needsSource}><Textarea maxLength={MAX_SOURCE} className="max-h-72 min-h-24" value={form.sourceText} onChange={(e) => set({ sourceText: e.target.value })} /></Field>
              <p className="text-xs text-muted-foreground">Không dán bài làm hoặc thông tin của học sinh: hệ thống không tự nhận ra hết được. Chỉ dùng tài liệu bạn được phép dùng.</p>
              <div className="flex flex-wrap items-center gap-2">
                <Button type="button" size="sm" variant="outline" disabled={reading} onClick={() => setPicking(true)}><FolderOpen aria-hidden /> Lấy từ kho</Button>
                <label className="inline-flex min-h-9 cursor-pointer items-center rounded-lg border px-3 text-sm font-medium hover:bg-muted has-focus-visible:ring-2 has-focus-visible:ring-ring">Đọc PDF trên máy<input type="file" accept="application/pdf,.pdf" className="sr-only" disabled={reading} onChange={(e) => { const f = e.target.files?.[0]; e.target.value = ""; if (f) void fromPdf(f.name, () => f.arrayBuffer()); }} /></label>
                <span className="text-xs text-muted-foreground">{reading ? "Đang đọc tệp…" : "Chưa đọc được Word, PowerPoint và ảnh."}</span>
              </div>
            </div>
            <div className="flex flex-wrap items-center gap-3">
              <Button type="button" disabled={!!wrong || reading} onClick={() => void write()}><Sparkles aria-hidden /> Viết nháp</Button>
              <span className="text-muted-foreground">{wrong || `Hôm nay còn ${usesLeft(status, "MATERIAL")} lượt.`}</span>
            </div>
          </fieldset>
        )}
        {note && <p role="status" className="rounded-lg bg-muted px-3 py-2">{note}</p>}
        <ErrorBox error={error ?? (data ? null : loadError)} onRetry={error ? undefined : () => void reload()} />
        {running && <div className="flex flex-wrap items-center gap-3 rounded-lg border border-primary/30 bg-accent p-3"><p role="status" className="flex min-w-0 flex-1 basis-60 items-center gap-2"><LoaderCircle className="size-4 shrink-0 animate-spin motion-reduce:animate-none" aria-hidden /> AI đang viết, có thể mất tới 3 phút. Bạn cứ soạn tiếp, bản nháp được giữ lại.</p><Button type="button" size="sm" variant="outline" disabled={pending} onClick={() => void cancel()}>Dừng</Button></div>}
        {task?.status === "FAILED" && <p role="status" className="rounded-lg bg-destructive/10 px-3 py-2">{task.message ?? "AI chưa viết được."} Nội dung bạn đang soạn không bị ảnh hưởng. Sửa yêu cầu hoặc bấm Viết nháp để thử lại.</p>}
        {task?.status === "CANCELLED" && <p role="status" className="text-muted-foreground">Đã dừng lần viết trước.</p>}
        {draft && (
          <section aria-label="Bản nháp của AI" className="grid grid-cols-[minmax(0,1fr)] gap-3">
            <div className="flex flex-wrap items-center justify-between gap-2"><h3 className="font-semibold text-heading">Bản nháp {task?.result.kind && KINDS[task.result.kind].toLowerCase()} <span className="font-normal text-muted-foreground">{fmtDateTime(task!.createdAt)}</span></h3>{rest.length > 1 && <Button type="button" size="sm" disabled={locked} onClick={() => insert(rest)}><Plus aria-hidden /> Chèn {rest.length} phần còn lại</Button>}</div>
            <p className="text-muted-foreground">AI có thể sai. Đọc và kiểm tra trước khi chèn. Phần chèn vào nằm sau nội dung đang có và chưa được lưu.</p>
            <ol className="grid grid-cols-[minmax(0,1fr)] gap-3">
              {pieces.map((p, i) => (
                <li key={key(i)} className="grid grid-cols-[minmax(0,1fr)] gap-2 rounded-lg border p-3">
                  <div className="flex flex-wrap items-center justify-between gap-2">
                    <h4 className="min-w-0 font-medium text-heading">{p.type === "activity" ? `${p.name}${p.minutes ? `, ${p.minutes} phút` : ""}` : p.type === "question" ? `${PIECE_LABEL.question} (${DIFFICULTY[p.question.difficulty - 1]})` : PIECE_LABEL[p.type]}</h4>
                    <div className="flex gap-2">{rewriteSource(p) && <Button type="button" size="sm" variant="ghost" disabled={running} onClick={() => again(rewriteSource(p)!)}><RefreshCw aria-hidden /> Viết lại</Button>}<Button type="button" size="sm" variant="outline" disabled={locked} onClick={() => insert([i])}><Plus aria-hidden /> {inserted.includes(key(i)) ? "Chèn lần nữa" : "Chèn"}</Button></div>
                  </div>
                  <MathText text={pieceText(p)} />
                </li>
              ))}
            </ol>
          </section>
        )}
        <AiConsentDialog role="TUTOR" open={consent} onClose={() => setConsent(false)} onAgreed={() => { setConsent(false); void reloadStatus(); }} />
        <ItemPicker title="Lấy chữ từ kho" kinds={["DOC", "LESSON", "HOMEWORK"]} many={false} open={picking} onClose={() => setPicking(false)} onPick={([i]) => { if (i.content === undefined || (i.content === null && !i.version)) void api<LibraryItem>(`/v1/coursework/library/items/${i.id}`).then(fromLibrary, (e: Error) => setNote(e.message)); else fromLibrary(i); }} />
      </div>
    </details>
  );
}
