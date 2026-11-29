"use client";
import { useState } from "react";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { Textarea } from "@/components/ui/textarea";
import { Empty, ErrorBox, PageTitle, useAction } from "@/components/common";
import { useLoad } from "@/hooks/use-load";
import { api, fmtDateTime } from "@/lib/api";
import type { Faq, FaqGap } from "@/types/api";

export type FaqDraft = { id?: string; question: string; answer: string; tags: string; status: Faq["status"]; sourceTicketId?: string | null };
export const NEW_FAQ: FaqDraft = { question: "", answer: "", tags: "", status: "PUBLISHED" };

/** Create (no id) or edit one FAQ entry; published entries feed the AI assistant (P17/P18). */
export function FaqForm({ draft, onSaved, onCancel }: { draft: FaqDraft; onSaved: () => void; onCancel?: () => void }) {
  const [f, setF] = useState(draft);
  const act = useAction();
  return (
    <form className="grid gap-3 text-sm" onSubmit={(e) => {
      e.preventDefault();
      void act.run(async () => {
        const body = { question: f.question, answer: f.answer, tags: f.tags, status: f.status, sourceTicketId: f.sourceTicketId ?? null };
        await api(f.id ? `/v1/care/support/faqs/${f.id}` : "/v1/care/support/faqs", { method: f.id ? "PUT" : "POST", body });
        onSaved();
      });
    }}>
      <div className="grid gap-1">
        <Label htmlFor="faq-q">Câu hỏi</Label>
        <Input id="faq-q" required maxLength={500} value={f.question} onChange={(e) => setF({ ...f, question: e.target.value })} />
      </div>
      <div className="grid gap-1">
        <Label htmlFor="faq-a">Câu trả lời</Label>
        <Textarea id="faq-a" required maxLength={4000} className="min-h-28" value={f.answer} onChange={(e) => setF({ ...f, answer: e.target.value })} />
      </div>
      <div className="grid gap-3 sm:grid-cols-[1fr_auto]">
        <div className="grid gap-1">
          <Label htmlFor="faq-tags">Từ khóa (cách nhau bằng dấu phẩy)</Label>
          <Input id="faq-tags" maxLength={300} placeholder="đổi lịch, hủy buổi" value={f.tags} onChange={(e) => setF({ ...f, tags: e.target.value })} />
        </div>
        <label className="flex items-center gap-1.5 self-end pb-1.5">
          <input type="checkbox" checked={f.status === "PUBLISHED"} onChange={(e) => setF({ ...f, status: e.target.checked ? "PUBLISHED" : "HIDDEN" })} /> Đăng (trợ lý AI dùng được)
        </label>
      </div>
      <ErrorBox error={act.error} />
      <div className="flex gap-2">
        <Button type="submit" size="sm" disabled={act.pending}>{f.id ? "Lưu" : "Thêm FAQ"}</Button>
        {onCancel && <Button type="button" size="sm" variant="ghost" onClick={onCancel}>Hủy</Button>}
      </div>
    </form>
  );
}

/** /support/faqs: every entry (hidden ones too) and the questions the assistant could not answer. */
export function FaqManager() {
  const { data, error, reload } = useLoad<Faq[]>("/v1/care/support/faqs");
  const [editing, setEditing] = useState<FaqDraft | null>(null);
  return (
    <>
      <PageTitle title="FAQ" description="Mục đã đăng là nguồn trả lời của trợ lý AI. Câu trả lời tốt trong phiếu hỗ trợ nên được chuyển thành FAQ.">
        <Button onClick={() => setEditing(NEW_FAQ)}>Thêm FAQ</Button>
      </PageTitle>
      <ErrorBox error={error} />
      <div className="grid gap-4 lg:grid-cols-[minmax(0,1.4fr)_minmax(0,1fr)]">
        <div className="grid content-start gap-3">
          {editing && (
            <Card>
              <CardHeader><CardTitle>{editing.id ? "Sửa FAQ" : "FAQ mới"}</CardTitle></CardHeader>
              <CardContent><FaqForm key={editing.id ?? "new"} draft={editing} onCancel={() => setEditing(null)} onSaved={() => { setEditing(null); void reload(); }} /></CardContent>
            </Card>
          )}
          {data?.length === 0 && <Empty>Chưa có FAQ.</Empty>}
          {data?.map((f) => (
            <div key={f.id} className={`grid gap-1 rounded-lg border p-3 text-sm ${f.status === "HIDDEN" ? "opacity-60" : ""}`}>
              <div className="flex items-start justify-between gap-2">
                <span className="font-medium">{f.question}</span>
                <Button size="sm" variant="ghost" onClick={() => setEditing({ ...f })}>Sửa</Button>
              </div>
              <p className="whitespace-pre-line text-muted-foreground">{f.answer}</p>
              <span className="text-xs text-muted-foreground">{f.status === "HIDDEN" ? "Đang ẩn" : "Đã đăng"}{f.tags && ` · ${f.tags}`}{f.sourceTicketId && " · từ phiếu hỗ trợ"}</span>
            </div>
          ))}
        </div>
        <Gaps onAnswer={(question) => setEditing({ ...NEW_FAQ, question })} />
      </div>
    </>
  );
}

function Gaps({ onAnswer }: { onAnswer: (question: string) => void }) {
  const { data, error, reload } = useLoad<FaqGap[]>("/v1/care/support/faq-gaps");
  const act = useAction();
  return (
    <Card className="self-start">
      <CardHeader><CardTitle>Trợ lý chưa trả lời được ({data?.length ?? 0})</CardTitle></CardHeader>
      <CardContent className="grid gap-2 text-sm">
        <ErrorBox error={error ?? act.error} />
        {data?.length === 0 && <p className="text-muted-foreground">Không có câu nào cần bổ sung.</p>}
        {data?.map((g) => (
          <div key={g.id} className="grid gap-1 rounded-md border p-2">
            <span>{g.question}</span>
            <span className="text-xs text-muted-foreground">{g.reason === "UNHELPFUL" ? "Bị đánh giá không hữu ích" : "Không tìm thấy câu trả lời"} · {fmtDateTime(g.createdAt)}</span>
            <div className="flex gap-2">
              <Button size="sm" variant="outline" onClick={() => onAnswer(g.question)}>Soạn FAQ</Button>
              <Button size="sm" variant="ghost" disabled={act.pending}
                onClick={() => act.run(async () => { await api(`/v1/care/support/faq-gaps/${g.id}/resolve`, { method: "POST" }); await reload(); })}>Đã xử lý</Button>
            </div>
          </div>
        ))}
      </CardContent>
    </Card>
  );
}
