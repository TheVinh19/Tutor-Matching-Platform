"use client";
import Link from "next/link";
import { useSearchParams } from "next/navigation";
import { useState } from "react";
import { BookOpenText, CopyCheck, Eye, FileStack, Redo2 } from "lucide-react";
import { Empty, ErrorBox, Loading, PageTitle, StatusBadge, useAction } from "@/components/common";
import { ConfirmModal } from "@/components/confirm-modal";
import { EditDialog, EditField } from "@/components/edit-dialog";
import { Modal } from "@/components/modal";
import { useToast } from "@/components/toast";
import { Button, buttonVariants } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { useDraft } from "@/hooks/use-draft";
import { useLoad } from "@/hooks/use-load";
import { api, ApiError, fmtClock, fmtDateTime } from "@/lib/api";
import { longDayText } from "@/lib/week";
import type { LearnerLesson, LessonPlan, LibraryItem, SessionLesson } from "@/types/api";
import { EMPTY_LESSON } from "../library/library-view";
import { ItemPicker } from "../library/item-picker";
import { LessonSelect } from "../materials/share-dialog";
import { ShownLesson } from "./learner-lesson";
import { LessonEditor } from "./lesson-editor";
import { cleaned, leftOver, planError, planForm, timeText, totalMinutes } from "./lesson-rules";
import { SaveBar } from "./lesson-template";
import { useLeaveGuard } from "./use-leave-guard";

const pathOf = (id: string, planId?: string | null) => `/v1/coursework/sessions/${id}/lesson${planId ? `?planId=${planId}` : ""}`;

/** On the page of a lesson: what the tutor has planned, in short. */
export function LessonPlanCard({ sessionId, planId }: { sessionId: string; planId: string }) {
  const { data, error, reload } = useLoad<SessionLesson>(pathOf(sessionId, planId));
  const href = `/tutor/sessions/${sessionId}/lesson?plan=${planId}`;
  return (
    <Card>
      <CardHeader><CardTitle><h2>Giáo án</h2></CardTitle></CardHeader>
      <CardContent className="grid gap-3 text-sm">
        {error ? <ErrorBox error={error} onRetry={reload} /> : !data ? <Loading className="h-16" /> : data.content ? (
          <>
            <p>{timeText(totalMinutes(data.content), data.minutes).text} · {data.content.activities.length} hoạt động{data.taught.length > 0 && `, đã dạy ${data.taught.length}`}{data.content.attachments.length > 0 && ` · ${data.content.attachments.length} tệp đính kèm`}</p>
            {data.content.activities.length > 0 && <ul className="list-disc pl-5 text-muted-foreground">{data.content.activities.slice(0, 5).map((a) => <li key={a.id} className="wrap-anywhere">{a.name} ({a.minutes} phút)</li>)}{data.content.activities.length > 5 && <li>và {data.content.activities.length - 5} hoạt động nữa</li>}</ul>}
            <Published lesson={data} />
          </>
        ) : <p className="text-muted-foreground">Buổi này chưa có giáo án.</p>}
        <Link href={href} className={buttonVariants({ variant: "outline", size: "sm", className: "w-fit" })}><BookOpenText aria-hidden /> {data?.content ? "Mở giáo án" : "Soạn giáo án"}</Link>
      </CardContent>
    </Card>
  );
}

function Published({ lesson: l }: { lesson: SessionLesson }) {
  return <p className="flex flex-wrap items-center gap-2">{!l.published ? <StatusBadge value={["Chưa công bố cho học sinh", "outline"]} /> : l.outdated ? <StatusBadge value={["Học sinh đang xem bản cũ", "warning"]} /> : <StatusBadge value={[`Đã công bố ${fmtDateTime(l.publishedAt)}`, "success"]} />}</p>;
}

/** /tutor/sessions/{id}/lesson */
export function SessionLessonPage({ id }: { id: string }) {
  const planId = useSearchParams().get("plan");
  const loaded = useLoad<SessionLesson>(pathOf(id, planId));
  const l = loaded.data;
  return (
    <>
      <Link href={`/tutor/sessions/${id}`} className="max-md:tap text-sm text-muted-foreground hover:text-primary">← Về buổi học</Link>
      <PageTitle title="Giáo án buổi học" description={l ? `${longDayText(l.startAt)}, ${fmtClock(l.startAt)} · ${l.minutes} phút` : undefined} />
      {!l ? loaded.error ? <ErrorBox error={loaded.error} onRetry={loaded.reload} /> : <Loading className="h-96" /> : <Body lesson={l} reload={loaded.reload} />}
    </>
  );
}

function Body({ lesson: l, reload }: { lesson: SessionLesson; reload: () => Promise<void> }) {
  const [writing, setWriting] = useState(false);
  const [picking, setPicking] = useState(false);
  const [replacing, setReplacing] = useState<LibraryItem | null>(null);
  const { pending, error, run } = useAction();
  const { toast, say } = useToast();
  const apply = (item: LibraryItem, overwrite: boolean) => run(async () => {
    try {
      await api(`/v1/coursework/sessions/${l.sessionId}/lesson/apply`, { method: "POST", body: { itemId: item.id, overwrite, ...(overwrite && { revision: l.revision }) } });
    } catch (e) {
      if (e instanceof ApiError && e.code === "LESSON_EXISTS" && !overwrite) return setReplacing(item);
      throw e;
    }
    setReplacing(null);
    await reload();
    say("Đã áp dụng giáo án mẫu");
  });
  return (
    <div className="grid grid-cols-[minmax(0,1fr)] gap-6">
      {toast}
      <ErrorBox error={replacing ? null : error} />
      {!l.content && !writing ? (
        <div className="grid justify-items-center gap-3">
          <Empty>Buổi này chưa có giáo án.</Empty>
          <div className="flex flex-wrap gap-2"><Button disabled={pending} onClick={() => setPicking(true)}><FileStack aria-hidden /> Dùng giáo án mẫu</Button><Button variant="outline" onClick={() => setWriting(true)}>Soạn mới</Button></div>
        </div>
      ) : <Editor key={l.sessionId} lesson={l} reload={reload} say={say} onTemplate={() => setPicking(true)} />}
      <ItemPicker title="Chọn giáo án mẫu" kinds={["LESSON"]} many={false} open={picking} onClose={() => setPicking(false)} onPick={([item]) => void apply(item, false)} />
      <ConfirmModal title="Thay giáo án đang có?" action="Thay bằng mẫu" variant="destructive" open={!!replacing} pending={pending} error={error} onClose={() => setReplacing(null)} onConfirm={() => void apply(replacing!, true)}>
        <p>Toàn bộ nội dung giáo án của buổi này bị thay bằng “{replacing?.title}”. Phần đã công bố cho học sinh giữ nguyên tới khi bạn công bố lại hoặc thu hồi.</p>
      </ConfirmModal>
    </div>
  );
}

function Editor({ lesson: l, reload, say, onTemplate }: { lesson: SessionLesson; reload: () => Promise<void>; say: (words: string) => void; onTemplate: () => void }) {
  const start: { plan: LessonPlan } = { plan: planForm(l.content ?? EMPTY_LESSON) };
  const [form, setForm] = useDraft(start);
  const [dialog, setDialog] = useState<"publish" | "carry" | "template" | null>(null);
  const { pending, error, run } = useAction();
  const dirty = JSON.stringify(form) !== JSON.stringify(start);
  useLeaveGuard(dirty);
  const base = `/v1/coursework/sessions/${l.sessionId}/lesson`;
  const rest = l.content ? leftOver(l.content, l.taught) : [];
  const saved = !!l.content && !dirty;
  return (
    <>
      <div className="flex flex-wrap items-center gap-2">
        <Published lesson={l} />
        <Button size="sm" variant="ghost" onClick={onTemplate}><FileStack aria-hidden /> Thay bằng giáo án mẫu</Button>
        {l.published && <Button size="sm" variant="ghost" disabled={pending} onClick={() => void run(async () => { await api(`${base}/unpublish`, { method: "POST" }); await reload(); say("Học sinh không còn thấy nội dung buổi học"); })}>Thu hồi công bố</Button>}
      </div>
      {/* What is typed while it is being saved would be lost when the answer comes. */}
      <fieldset disabled={pending} className="contents"><LessonEditor value={form.plan} minutes={l.minutes} known={l.materials} onChange={(plan) => setForm({ plan })} taught={saved ? l.taught : undefined} give={(itemId) => `/tutor/homework/new?mau=${itemId}&lop=${l.planId}&buoi=${l.sessionId}`}
        onTaught={(activityIds) => void run(async () => { await api(`${base}/taught`, { method: "POST", body: { activityIds } }); await reload(); })} /></fieldset>
      <SaveBar dirty={dirty} wrong={planError(form.plan)} pending={pending} error={dialog ? null : error}
        onSave={() => void run(async () => { const plan = cleaned(form.plan); await api(base, { method: "PUT", body: { revision: l.revision, content: plan } }); setForm({ plan }); await reload(); say("Đã lưu giáo án"); })}>
        <Button variant="outline" disabled={!saved} onClick={() => setDialog("publish")}><Eye aria-hidden /> Công bố cho học sinh</Button>
        <Button variant="outline" disabled={!saved || !rest.length} onClick={() => setDialog("carry")}><Redo2 aria-hidden /> Chuyển phần chưa dạy</Button>
        <Button variant="outline" disabled={!saved} onClick={() => setDialog("template")}><CopyCheck aria-hidden /> Lưu thành mẫu</Button>
      </SaveBar>
      <Modal title="Công bố cho học sinh" open={dialog === "publish"} onClose={() => setDialog(null)} wide>
        {dialog === "publish" && l.content && <Publish lesson={l} plan={l.content} onDone={async () => { await reload(); setDialog(null); say("Đã công bố"); }} />}
      </Modal>
      <EditDialog title="Chuyển phần chưa dạy" open={dialog === "carry"} onClose={() => setDialog(null)} start={{ to: "" }} submit="Chuyển" save={async (f) => { await api(`${base}/carry`, { method: "POST", body: { toSessionId: f.to, activityIds: rest.map((a) => a.id) } }); say("Đã chép sang giáo án của buổi được chọn"); }}>
        {({ form: f, set }) => (
          <>
            <p>{rest.length} hoạt động chưa đánh dấu “Đã dạy xong” được chép vào cuối giáo án của buổi bạn chọn:</p>
            <ul className="list-disc pl-5 text-muted-foreground">{rest.map((a) => <li key={a.id} className="wrap-anywhere">{a.name}</li>)}</ul>
            <LessonSelect planId={l.planId} without={l.sessionId} value={f.to} onChange={(to) => set({ to })} />
          </>
        )}
      </EditDialog>
      <EditDialog title="Lưu thành giáo án mẫu" open={dialog === "template"} onClose={() => setDialog(null)} start={{ title: "" }} submit="Lưu vào kho" check={(f) => ({ title: f.title.trim() ? "" : "Nhập tên giáo án" })}
        save={async (f) => { await api(`${base}/template`, { method: "POST", body: { id: crypto.randomUUID(), title: f.title.trim() } }); say("Đã lưu vào kho"); }}>
        {(editing) => <><p className="rounded-lg bg-warning-soft px-3 py-2 text-warning">Ghi chú riêng không được chép. Hãy rà lại nội dung nếu có nhắc tên học sinh, vì mẫu này sẽ dùng cho lớp khác.</p><EditField editing={editing} name="title" label="Tên giáo án" required max={160} /></>}
      </EditDialog>
    </>
  );
}

/** The preview comes from the server: it is exactly what will be kept for the learner. */
function Publish({ lesson: l, plan, onDone }: { lesson: SessionLesson; plan: LessonPlan; onDone: () => Promise<void> }) {
  const [goals, setGoals] = useState(l.published ? l.published.goals.length > 0 : plan.goals.length > 0);
  const [ids, setIds] = useState(l.publishedIds.filter((id) => plan.activities.some((a) => a.id === id)));
  const [withMaterials, setWithMaterials] = useState(true);
  const preview = useLoad<LearnerLesson>(`/v1/coursework/sessions/${l.sessionId}/lesson/preview?${new URLSearchParams({ goals: String(goals), activityIds: ids.join(",") })}`);
  const { pending, error, run } = useAction();
  const linked = plan.activities.filter((a) => ids.includes(a.id)).reduce((n, a) => n + a.itemIds.length, 0);
  const none = !ids.length && !(goals && plan.goals.length);
  const box = "mt-0.5 size-4 shrink-0 accent-primary";
  return (
    <div className="grid grid-cols-[minmax(0,1fr)] gap-4 text-sm">
      <fieldset className="grid gap-2">
        <legend className="mb-2 font-medium">Chọn phần học sinh được xem</legend>
        {plan.goals.length > 0 && <label className="flex items-start gap-2"><input type="checkbox" className={box} checked={goals} onChange={(e) => setGoals(e.target.checked)} />Mục tiêu</label>}
        {plan.activities.map((a) => <label key={a.id} className="flex items-start gap-2"><input type="checkbox" className={box} checked={ids.includes(a.id)} onChange={(e) => setIds(e.target.checked ? [...ids, a.id] : ids.filter((x) => x !== a.id))} /><span className="min-w-0 wrap-anywhere">{a.name}</span></label>)}
        {!plan.goals.length && !plan.activities.length && <p className="text-muted-foreground">Giáo án này chỉ có phần riêng của bạn. Thêm hoạt động rồi công bố, hoặc chia sẻ tài liệu ở trang buổi học.</p>}
      </fieldset>
      {linked > 0 && <label className="flex items-start gap-2"><input type="checkbox" className={box} checked={withMaterials} onChange={(e) => setWithMaterials(e.target.checked)} />Mở luôn {linked} tài liệu gắn với các hoạt động đã chọn</label>}
      <section className="grid grid-cols-[minmax(0,1fr)] gap-2">
        <h3 className="font-medium">Học sinh sẽ thấy</h3>
        <div className="rounded-xl border p-4">{preview.error ? <ErrorBox error={preview.error} onRetry={preview.reload} /> : none ? <p className="text-muted-foreground">Chưa chọn phần nào.</p> : preview.data && !preview.loading ? <ShownLesson lesson={preview.data} /> : <Loading className="h-16" />}</div>
      </section>
      <ErrorBox error={error} />
      <div className="sticky -bottom-1 -mb-1 flex justify-end border-t bg-white pt-3 pb-1">
        <Button disabled={none || pending || preview.loading || !!preview.error} onClick={() => void run(async () => { await api(`/v1/coursework/sessions/${l.sessionId}/lesson/publish`, { method: "POST", body: { revision: l.revision, goals, activityIds: ids, withMaterials } }); await onDone(); })}>{pending ? "Đang công bố…" : "Công bố"}</Button>
      </div>
    </div>
  );
}
