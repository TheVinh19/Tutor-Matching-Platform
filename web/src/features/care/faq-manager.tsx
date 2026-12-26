"use client";
import { useState } from "react";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Textarea } from "@/components/ui/textarea";
import { Empty, ErrorBox, Field, NativeSelect, PageTitle, StatusBadge, TabBar, useAction } from "@/components/common";
import { Modal } from "@/components/modal";
import { FAQ_STATUS, TICKET_CATEGORY } from "@/config/labels";
import { adminFaq, CATEGORY_GROUPS } from "@/config/support";
import { useLoad } from "@/hooks/use-load";
import { api, fmtDateTime } from "@/lib/api";
import type { Faq, FaqGap, FaqStatus, TicketCategory } from "@/types/api";

export type FaqDraft = Pick<Faq, "question" | "answer" | "tags" | "category" | "sourceTicketId" | "replacesId"> & { id?: string; status: FaqStatus };
export const NEW_FAQ: FaqDraft = { question: "", answer: "", tags: "", category: "OTHER", status: "DRAFT", sourceTicketId: null, replacesId: null };

export function CategorySelect(props: Omit<React.ComponentProps<typeof NativeSelect>, "children">) {
  return (
    <NativeSelect {...props}>
      {CATEGORY_GROUPS.map((g) => <optgroup key={g.title} label={g.title}>{g.items.map((c) => <option key={c} value={c}>{TICKET_CATEGORY[c]}</option>)}</optgroup>)}
    </NativeSelect>
  );
}

/**
 * Creates (no id) or changes one entry. Published ones are public and feed the AI assistant. Money, penalties, rank and disputes: staff save
 * a draft, an admin publishes it; care-service decides, this form only does not offer what it would refuse. draftOnly: written by AI, so it is
 * saved as a draft first and published from the list, after somebody has read it again.
 */
export function FaqForm({ draft, admin, draftOnly, onSaved }: { draft: FaqDraft; admin?: boolean; draftOnly?: boolean; onSaved: () => void }) {
  const [f, setF] = useState(draft);
  const [checked, setChecked] = useState(false);
  const act = useAction();
  const mayPublish = admin || !(adminFaq(f.category) || adminFaq(draft.category));
  const save = (status: FaqStatus) => act.run(async () => {
    const { id, ...body } = f;
    await api(id ? `/v1/care/support/faqs/${id}` : "/v1/care/support/faqs", { method: id ? "PUT" : "POST", body: { ...body, status, privacyChecked: checked } });
    onSaved();
  });
  const published = draft.status === "PUBLISHED";
  return (
    <form className="grid gap-4" onSubmit={(e) => { e.preventDefault(); void save(draft.status); }}>
      {f.replacesId && <p className="rounded-lg bg-info-soft px-3 py-2 text-sm text-info">Khi bản này được xuất bản, câu trả lời cũ tự ẩn.</p>}
      <Field label="Câu hỏi"><Input required maxLength={500} value={f.question} onChange={(e) => setF({ ...f, question: e.target.value })} /></Field>
      <Field label="Câu trả lời"><Textarea required maxLength={4000} className="min-h-36" value={f.answer} onChange={(e) => setF({ ...f, answer: e.target.value })} /></Field>
      <div className="grid gap-4 sm:grid-cols-2">
        <Field label="Danh mục"><CategorySelect value={f.category} onChange={(e) => setF({ ...f, category: e.target.value as TicketCategory })} /></Field>
        <Field label="Từ khóa" optional><Input maxLength={300} placeholder="đổi lịch, hủy buổi" value={f.tags} onChange={(e) => setF({ ...f, tags: e.target.value })} /></Field>
      </div>
      {f.sourceTicketId && !published && !draftOnly && (
        <label className="flex items-start gap-2 text-sm"><input type="checkbox" className="mt-1" checked={checked} onChange={(e) => setChecked(e.target.checked)} />
          Đã bỏ tên người, số tiền, mã giao dịch và chi tiết riêng (cần cho việc xuất bản)</label>
      )}
      {!mayPublish && !draftOnly && <p className="text-sm text-muted-foreground">Nội dung về tiền, vi phạm, Hạng và tranh chấp do Quản trị viên xuất bản. Bạn lưu bản nháp để chờ duyệt.</p>}
      <ErrorBox error={act.error} />
      <div className="flex flex-wrap gap-2">
        <Button type="submit" variant={published || draftOnly ? "default" : "outline"} disabled={act.pending || (published && !mayPublish)}>{published ? "Lưu" : draft.status === "HIDDEN" ? "Lưu, vẫn ẩn" : "Lưu bản nháp"}</Button>
        {!published && mayPublish && !draftOnly && (
          <Button type="button" disabled={act.pending || !f.question.trim() || !f.answer.trim() || (!!f.sourceTicketId && !checked)} onClick={() => void save("PUBLISHED")}>Xuất bản</Button>
        )}
        {published && mayPublish && <Button type="button" variant="outline" disabled={act.pending} onClick={() => void save("HIDDEN")}>Ẩn câu này</Button>}
      </div>
    </form>
  );
}

const TABS = [["PUBLISHED", "Đã xuất bản"], ["DRAFT", "Bản nháp"], ["HIDDEN", "Đã ẩn"], ["GAPS", "Câu chưa giải đáp"]] as const;

/** /support/faqs: every entry, and the questions the assistant could not answer. */
export function FaqManager() {
  const { data, error, reload } = useLoad<Faq[]>("/v1/care/support/faqs");
  const [tab, setTab] = useState<(typeof TABS)[number][0]>("PUBLISHED");
  const [editing, setEditing] = useState<FaqDraft | null>(null);
  return (
    <>
      <PageTitle title="Kho kiến thức" description="Câu đã xuất bản hiện ở trang trợ giúp công khai và là nguồn trả lời của trợ lý AI.">
        <Button onClick={() => setEditing(NEW_FAQ)}>Thêm câu hỏi</Button>
      </PageTitle>
      <TabBar tabs={TABS} value={tab} onChange={setTab} />
      <ErrorBox error={error} onRetry={() => void reload()} />
      {tab === "GAPS" ? <Gaps onAnswer={(question) => setEditing({ ...NEW_FAQ, question })} /> : data && <FaqList faqs={data.filter((f) => f.status === tab)} onEdit={setEditing} />}
      <Modal wide title={editing?.id ? "Sửa câu hỏi" : editing?.replacesId ? "Bản sửa chờ duyệt" : "Câu hỏi mới"} open={editing !== null} onClose={() => setEditing(null)}>
        {editing && <FaqForm draft={editing} onSaved={() => { setEditing(null); void reload(); }} />}
      </Modal>
    </>
  );
}

/** admin: may change every entry. Staff write a replacement for a published one they may not change. */
export function FaqList({ faqs, admin, onEdit }: { faqs: Faq[]; admin?: boolean; onEdit: (draft: FaqDraft) => void }) {
  if (faqs.length === 0) return <Empty>Không có câu hỏi nào ở mục này.</Empty>;
  return (
    <ul className="grid gap-2">
      {faqs.map((f) => (
        <li key={f.id} className="grid gap-1.5 rounded-lg border bg-white p-3 text-sm">
          <div className="flex items-start justify-between gap-2">
            <span className="min-w-0 font-medium text-heading wrap-anywhere">{f.question}</span>
            {admin || f.status === "DRAFT" || !adminFaq(f.category) ? <Button size="sm" variant="outline" onClick={() => onEdit(f)}>Sửa</Button>
              : f.status === "PUBLISHED" && <Button size="sm" variant="outline" onClick={() => onEdit({ ...f, id: undefined, status: "DRAFT", sourceTicketId: null, replacesId: f.id })}>Đề xuất sửa</Button>}
          </div>
          <p className="whitespace-pre-line text-muted-foreground wrap-anywhere">{f.answer}</p>
          <span className="flex flex-wrap items-center gap-1.5 text-xs text-muted-foreground">
            <StatusBadge value={FAQ_STATUS[f.status]} /> {TICKET_CATEGORY[f.category]}{f.tags && ` · ${f.tags}`}{f.replacesId && " · thay cho câu đang hiện"}{f.sourceTicketId && " · từ yêu cầu hỗ trợ"} · sửa {fmtDateTime(f.updatedAt)}
          </span>
        </li>
      ))}
    </ul>
  );
}

function Gaps({ onAnswer }: { onAnswer: (question: string) => void }) {
  const { data, error, reload } = useLoad<FaqGap[]>("/v1/care/support/faq-gaps");
  const act = useAction();
  return (
    <div className="grid gap-2 text-sm">
      <ErrorBox error={error ?? act.error} />
      {data?.length === 0 && <Empty>Không có câu nào cần bổ sung.</Empty>}
      {data?.map((g) => (
        <div key={g.id} className="grid gap-1.5 rounded-lg border bg-white p-3">
          <span className="wrap-anywhere">{g.question}</span>
          <span className="text-xs text-muted-foreground">{g.reason === "UNHELPFUL" ? "Bị đánh giá không hữu ích" : "Không tìm thấy câu trả lời"} · {fmtDateTime(g.createdAt)}</span>
          <div className="flex gap-2">
            <Button size="sm" variant="outline" onClick={() => onAnswer(g.question)}>Soạn câu trả lời</Button>
            <Button size="sm" variant="ghost" disabled={act.pending}
              onClick={() => act.run(async () => { await api(`/v1/care/support/faq-gaps/${g.id}/resolve`, { method: "POST" }); await reload(); })}>Đã xử lý</Button>
          </div>
        </div>
      ))}
    </div>
  );
}
