"use client";
import { useState } from "react";
import { CheckCircle2, Send } from "lucide-react";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { Textarea } from "@/components/ui/textarea";
import { ErrorBox, Field, NativeSelect, Skeleton, StatusBadge, useAction } from "@/components/common";
import { AI_FEATURE, AI_PROMPT_STATUS } from "@/config/labels";
import { useLoad } from "@/hooks/use-load";
import { api, fmtDateTime } from "@/lib/api";
import type { AiFeature, AiPrompt } from "@/types/api";

const PATH = "/v1/ai/admin/prompts";
const FEATURES = (Object.keys(AI_FEATURE) as AiFeature[]).filter((f) => f !== "TEST");

/** Tab "Hướng dẫn cho AI": the content guidance of each feature, in versions. The task, the safety rules and the answer's form are not here. */
export function AiPrompts() {
  const { data, error, reload } = useLoad<AiPrompt[]>(PATH);
  const [feature, setFeature] = useState<AiFeature>("CHAT");
  const [guidance, setGuidance] = useState("");
  const [note, setNote] = useState("");
  const [saved, setSaved] = useState<string | null>(null);
  const save = useAction();
  const use = useAction();
  const versions = data?.filter((p) => p.feature === feature);

  return (
    <div className="grid grid-cols-[minmax(0,1fr)] gap-4 text-sm">
      <p className="text-muted-foreground">
        Phần này được thêm vào sau quy tắc an toàn và trước mô tả đầu ra của mỗi chức năng. Quy tắc an toàn nằm trong mã nguồn nên không sửa hay tắt được ở đây.
        Phiên bản đã lưu không sửa lại được; muốn đổi thì lưu phiên bản mới. Nhật ký AI ghi phiên bản của từng lần gọi.
      </p>
      <label className="flex flex-wrap items-center gap-2 font-medium">Chức năng
        <NativeSelect className="w-60" value={feature} onChange={(e) => { setFeature(e.target.value as AiFeature); setGuidance(""); setNote(""); setSaved(null); }}>
          {FEATURES.map((f) => <option key={f} value={f}>{AI_FEATURE[f]}</option>)}
        </NativeSelect>
      </label>
      <div className="grid items-start gap-4 lg:grid-cols-2">
        <div className="grid grid-cols-[minmax(0,1fr)] gap-3">
          <ErrorBox error={error} onRetry={() => void reload()} />
          <ErrorBox error={use.error} />
          {!data && !error && <div role="status"><span className="sr-only">Đang tải</span><Skeleton className="h-40 w-full" /></div>}
          <ul className="grid gap-3" aria-label={`Các phiên bản của ${AI_FEATURE[feature]}`}>
            {versions?.map((p) => (
              <li key={p.id} className="grid gap-2 rounded-xl border bg-card p-4">
                <div className="flex flex-wrap items-center gap-2">
                  <strong className="text-heading">Phiên bản {p.version}</strong>
                  <StatusBadge value={AI_PROMPT_STATUS[p.status]} />
                  {p.createdBy && <span className="text-xs text-muted-foreground">{fmtDateTime(p.createdAt)}</span>}
                </div>
                {p.note && <p className="break-words text-muted-foreground">{p.note}</p>}
                {p.guidance && <p className="max-h-60 overflow-y-auto rounded-lg bg-muted p-2.5 break-words whitespace-pre-wrap">{p.guidance}</p>}
                <div className="flex flex-wrap gap-2">
                  {p.status !== "ACTIVE" && (
                    <Button size="sm" disabled={use.pending} onClick={() => void use.run(async () => { await api(`${PATH}/${p.id}/activate`, { method: "POST" }); setSaved(null); await reload(); })}>
                      {p.status === "ARCHIVED" ? "Dùng lại phiên bản này" : "Kích hoạt"}
                    </Button>
                  )}
                  {p.guidance && <Button size="sm" variant="outline" onClick={() => { setGuidance(p.guidance); setSaved(null); }}>Chép sang khung soạn</Button>}
                </div>
              </li>
            ))}
          </ul>
        </div>
        <div className="grid grid-cols-[minmax(0,1fr)] gap-4">
          <Card>
            <CardHeader className="border-b"><CardTitle>Soạn phiên bản mới</CardTitle></CardHeader>
            <CardContent>
              <form className="grid gap-3" onSubmit={(e) => {
                e.preventDefault();
                void save.run(async () => {
                  const made = await api<AiPrompt>(PATH, { method: "POST", body: { feature, guidance, note: note || null } });
                  await reload();
                  setGuidance("");
                  setNote("");
                  setSaved(`Đã lưu phiên bản ${made.version} ở dạng nháp. Bấm Kích hoạt để dùng.`);
                });
              }}>
                <Field label="Hướng dẫn nội dung" hint="Ví dụ: ưu tiên bài toán gắn với đời sống; câu hỏi không dài quá ba câu.">
                  <Textarea required rows={7} maxLength={4000} value={guidance} onChange={(e) => { setGuidance(e.target.value); setSaved(null); }} />
                </Field>
                <Field label="Ghi chú" optional><Input maxLength={500} placeholder="Vì sao đổi" value={note} onChange={(e) => setNote(e.target.value)} /></Field>
                <ErrorBox error={save.error} />
                {saved && <p role="status" className="flex items-center gap-1.5 font-medium text-success"><CheckCircle2 className="size-4 shrink-0" aria-hidden />{saved}</p>}
                <Button type="submit" className="w-fit" disabled={save.pending || !guidance.trim()}>{save.pending ? "Đang lưu…" : "Lưu bản nháp"}</Button>
              </form>
            </CardContent>
          </Card>
          <TryGuidance guidance={guidance} />
        </div>
      </div>
    </div>
  );
}

/** Sends the text being written, not a saved version, with the settings in use. */
function TryGuidance({ guidance }: { guidance: string }) {
  const [message, setMessage] = useState("Xin chào, bạn giúp được gì?");
  const [answer, setAnswer] = useState<string | null>(null);
  const act = useAction();
  return (
    <Card>
      <CardHeader className="border-b"><CardTitle>Thử trước khi lưu</CardTitle></CardHeader>
      <CardContent className="grid gap-3">
        <p className="text-muted-foreground">Gửi tin nhắn này kèm quy tắc an toàn và hướng dẫn đang soạn, theo cấu hình AI đang dùng. Tính lượt của bạn và ghi nhật ký (Thử prompt).</p>
        <Textarea aria-label="Tin nhắn thử" rows={2} maxLength={4000} value={message} onChange={(e) => setMessage(e.target.value)} />
        <Button type="button" variant="outline" className="w-fit" disabled={act.pending || !message.trim() || !guidance.trim()} onClick={() => {
          setAnswer(null);
          void act.run(async () => setAnswer((await api<{ response: string }>("/v1/ai/admin/config/test-prompt", { method: "POST", body: { prompt: message.trim(), guidance } })).response));
        }}><Send aria-hidden />{act.pending ? "Đang gọi…" : "Gửi thử"}</Button>
        <ErrorBox error={act.error} />
        {answer && <p role="status" className="rounded-lg bg-muted p-3 break-words whitespace-pre-wrap">{answer}</p>}
      </CardContent>
    </Card>
  );
}
