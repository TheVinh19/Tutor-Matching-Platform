"use client";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { useState } from "react";
import { Archive, CalendarClock, CopyCheck, Eye, LockKeyhole, LockKeyholeOpen, MessageSquareWarning, Pencil, Replace, Send, Trash2, Users } from "lucide-react";
import { Empty, ErrorBox, Loading, PageTitle, StatusBadge, useAction } from "@/components/common";
import { ConfirmModal } from "@/components/confirm-modal";
import { EditDialog, EditField } from "@/components/edit-dialog";
import { RowMenu } from "@/components/row-menu";
import { useToast } from "@/components/toast";
import { Button } from "@/components/ui/button";
import { UrlTabs } from "@/components/url-tabs";
import { ANSWER_MODE, HOMEWORK_GRADING, HOMEWORK_PROGRESS, HOMEWORK_STATUS, SOLUTION_POLICY, SUBMISSION_STATE } from "@/config/labels";
import { learnerTag } from "@/features/booking/courses";
import { useMyPlans } from "@/features/booking/use-my-plans";
import { useCatalog } from "@/features/tutors/catalog";
import { useLoad } from "@/hooks/use-load";
import { useOnReturn } from "@/hooks/use-on-return";
import { api, fmtDateTime } from "@/lib/api";
import { appNow, fromInputTime, toInputTime } from "@/lib/app-time";
import type { TutorHomework } from "@/types/api";
import { Discussion } from "../grading/discussion";
import { scoreText } from "../grading/result";
import { EditHomework } from "./give-homework";
import { Corrections, HomeworkBody, shownToTutor } from "./homework-body";
import { dueBody, dueError, dueForm } from "./homework-form";
import { DueFields } from "./settings-fields";

type Dialog = "schedule" | "due" | "reopen" | "correct" | "template" | "close" | "archive" | "cancel" | "solution";

/** /tutor/homework/{id} */
export function TutorHomeworkDetail({ id, accountId }: { id: string; accountId: string }) {
  const path = `/v1/coursework/homework/${id}`;
  const router = useRouter();
  const loaded = useLoad<TutorHomework>(path);
  const plans = useMyPlans("TUTOR");
  const { subjectLevel } = useCatalog();
  const [dialog, setDialog] = useState<Dialog | null>(null);
  const [editing, setEditing] = useState(false);
  const { pending, error, run } = useAction();
  const { toast, say } = useToast();
  useOnReturn(() => { if (!editing) void loaded.reload(); });
  const back = <Link href="/tutor/homework?muc=da-giao" className="max-md:tap text-sm text-muted-foreground hover:text-primary">← Bài tập đã giao</Link>;
  const d = loaded.data;
  if (!d) return <>{back}<PageTitle title="Bài tập" />{loaded.error ? <ErrorBox error={loaded.error} onRetry={loaded.reload} /> : <Loading className="h-96" />}</>;
  const h = d.homework;
  const plan = plans.data?.find((p) => p.id === h.planId);
  const planned = h.status === "DRAFT" || h.status === "SCHEDULED";
  const running = h.status === "OPEN" || h.status === "CLOSED";
  const hidden = !h.solutionReleasedAt;
  const lines = [...d.submissions].sort((a, b) => b.no - a.no);
  const close = () => setDialog(null);
  const post = async (what: string, body: object | undefined, words: string) => { await api(`${path}/${what}`, { method: "POST", body }); await loaded.reload(); say(words); };
  const act = (what: string, words: string, body?: object) => run(async () => { await post(what, body, words); close(); });
  const show = (what: Dialog) => () => setDialog(what);

  if (editing) return <>{toast}<PageTitle title="Sửa bài tập" /><EditHomework h={d} onDone={async () => { await loaded.reload(); say("Đã lưu thay đổi"); }} onClose={() => setEditing(false)} /></>;
  const facts: [string, React.ReactNode][] = [
    ["Học sinh", plan ? <Link href={`/tutor/plans/${h.planId}?tab=bai-tap`} className="hover:underline">{learnerTag(plan)} · {subjectLevel(plan)}</Link> : "Lớp"],
    ["Hạn nộp", h.dueMode === "NONE" ? "Không có hạn" : h.dueWaiting ? "Chờ lịch mới của buổi học" : h.dueAt ? `${fmtDateTime(h.dueAt)}${h.dueMode === "NEXT_SESSION" ? " (buổi kế tiếp)" : ""}` : "Tính theo buổi kế tiếp khi giao"],
    ["Sau hạn", h.dueMode === "NONE" ? null : h.latePolicy === "REFUSE" ? "Không nhận bài" : h.lateUntil ? `Nhận bài muộn tới ${fmtDateTime(h.lateUntil)}` : "Vẫn nhận bài muộn"],
    ["Cách làm", `${ANSWER_MODE[h.answerMode]}, nộp tối đa ${h.maxSubmissions} lần`],
    ["Cách chấm", `${HOMEWORK_GRADING[h.grading]}${h.maxPoints ? `, thang ${h.maxPoints.toLocaleString("vi-VN")} điểm` : ""}`],
    ["Đáp án", h.solutionReleasedAt ? `Học sinh xem được từ ${fmtDateTime(h.solutionReleasedAt)}` : SOLUTION_POLICY[h.solutionPolicy]],
    ["Nhắc hạn", h.dueMode === "NONE" ? null : h.remind ? "Có nhắc" : "Không nhắc"],
    ["Giao lúc", h.openedAt ? fmtDateTime(h.openedAt) : h.status === "SCHEDULED" ? `Hẹn ${fmtDateTime(h.openAt)}` : null],
  ];
  return (
    <>
      {toast}
      {back}
      <PageTitle title={h.title}><div className="flex flex-wrap items-center gap-2">
        <StatusBadge value={HOMEWORK_STATUS[h.status]} />
        {h.openedAt && h.status !== "CANCELLED" && <StatusBadge value={HOMEWORK_PROGRESS[d.progress]} />}
        {planned && <Button disabled={pending} onClick={() => void act("open", "Đã giao bài", {})}><Send aria-hidden /> Giao ngay</Button>}
        <RowMenu label={h.title} actions={[
          (planned || h.status === "OPEN" && !lines.length && hidden) && { label: "Sửa bài", icon: Pencil, run: () => setEditing(true) },
          planned && { label: "Hẹn giờ giao", icon: CalendarClock, run: show("schedule") },
          running && hidden && { label: "Đổi hạn nộp", icon: CalendarClock, run: show("due") },
          running && { label: "Đính chính", icon: MessageSquareWarning, run: show("correct") },
          h.status === "OPEN" && { label: "Đóng nhận bài", icon: LockKeyhole, run: show("close") },
          h.status === "CLOSED" && hidden && { label: "Mở nhận bài lại", icon: LockKeyholeOpen, run: show("reopen") },
          running && hidden && { label: "Mở đáp án cho học sinh", icon: Eye, run: show("solution") },
          running && { label: "Giao bài thay thế", icon: Replace, run: () => router.push(`/tutor/homework/new?thay=${id}`) },
          { label: "Giao cho lớp khác", icon: Users, run: () => router.push(`/tutor/homework/new?tu=${id}`) },
          { label: "Lưu thành bài tập mẫu", icon: CopyCheck, run: show("template") },
          h.status === "CLOSED" && { label: "Lưu trữ", icon: Archive, run: show("archive") },
          (planned || running) && { label: planned ? "Xóa bài" : "Hủy bài", icon: Trash2, danger: true, run: show("cancel") },
        ]} />
      </div></PageTitle>
      <div className="grid grid-cols-[minmax(0,1fr)] gap-6">
        <ErrorBox error={dialog ? null : error} />
        {d.sessionStopped && running && <p className="rounded-xl bg-warning-soft px-4 py-3 text-sm text-warning">Buổi học gắn với bài này đã hủy. Bài vẫn nhận bài nộp bình thường. Đổi hạn hoặc hủy bài nếu cần.</p>}
        {h.dueWaiting && running && <p className="rounded-xl bg-warning-soft px-4 py-3 text-sm text-warning">Buổi dùng làm hạn nộp đang chờ lịch mới. Học sinh vẫn nộp được, hạn được đặt lại khi buổi có giờ.</p>}
        {h.replacesId && <p className="text-sm text-muted-foreground">Bài này thay cho <Link href={`/tutor/homework/${h.replacesId}`} className="text-primary hover:underline">một bài đã hủy</Link>.</p>}
        <dl className="grid gap-x-6 gap-y-3 rounded-xl border bg-white p-4 text-sm sm:grid-cols-2 lg:grid-cols-4">{facts.filter(([, v]) => v).map(([k, v]) => <div key={k} className="min-w-0"><dt className="text-muted-foreground">{k}</dt><dd className="font-medium wrap-anywhere">{v}</dd></div>)}</dl>
        <UrlTabs label="Bài tập" initial={planned ? "de-bai" : "bai-nop"} tabs={[
          { id: "bai-nop", title: lines.length ? `Bài nộp (${lines.length})` : "Bài nộp", content: !lines.length ? <Empty>{planned ? "Bài chưa được giao." : "Học sinh chưa nộp bài."}</Empty> : (
            <ul className="grid gap-px overflow-hidden rounded-xl border bg-border">
              {lines.map((s) => (
                <li key={s.no}><Link href={`/tutor/homework/${id}/submissions/${s.no}`} className="flex flex-wrap items-center justify-between gap-2 bg-white px-4 py-3 text-sm outline-none hover:bg-muted focus-visible:ring-2 focus-visible:ring-ring focus-visible:ring-inset">
                  <span className="grid"><span className="font-medium">Lần nộp {s.no}</span><span className="text-muted-foreground">{fmtDateTime(s.submittedAt)}</span></span>
                  <span className="flex flex-wrap items-center gap-1.5"><StatusBadge value={SUBMISSION_STATE[s.state]} />{s.late && <StatusBadge value={["Nộp muộn", "warning"]} />}{s.correction && <StatusBadge value={["Bài sửa", "outline"]} />}{s.correctedAt && <StatusBadge value={["Đã sửa kết quả", "outline"]} />}{s.score !== null && <span className="font-semibold text-heading">{scoreText(s.score, h.maxPoints)}</span>}</span>
                </Link></li>
              ))}
            </ul>
          ) },
          { id: "de-bai", title: "Đề và đáp án", content: <div className="grid grid-cols-[minmax(0,1fr)] gap-4"><Corrections notes={d.notes} /><div className="rounded-xl border bg-white p-4 md:p-6"><HomeworkBody c={shownToTutor(d.content, d.files)} /></div></div> },
          ...(h.openedAt ? [{ id: "trao-doi", title: d.unread ? `Trao đổi (${d.unread} mới)` : "Trao đổi", content: <Discussion id={id} role="TUTOR" mine={accountId} onRead={() => void loaded.reload()} /> }] : []),
          { id: "lich-su", title: "Lịch sử", content: <ol className="grid gap-3 text-sm">{[...d.events].reverse().map((e, i) => <li key={i} className="grid gap-0.5 border-l-2 pl-3"><span>{eventText(e.kind, e.detail)}{!e.actorId && " (tự động)"}</span><span className="text-xs text-muted-foreground">{fmtDateTime(e.createdAt)}</span></li>)}</ol> },
        ]} />
      </div>

      <EditDialog title="Hẹn giờ giao" open={dialog === "schedule"} onClose={close} start={{ at: h.openAt ? toInputTime(h.openAt) : "" }} submit="Hẹn giờ" check={(f) => ({ at: Date.parse(fromInputTime(f.at) ?? "") > appNow() ? "" : "Chọn một giờ ở tương lai" })} save={(f) => post("open", { at: fromInputTime(f.at) }, "Đã hẹn giờ giao")}>
        {(editing) => <EditField editing={editing} name="at" label="Giao lúc" type="datetime-local" required />}
      </EditDialog>
      <EditDialog title="Đổi hạn nộp" open={dialog === "due"} onClose={close} start={dueForm(h)} save={(f) => { const wrong = dueError(f, appNow()); if (wrong) throw new Error(wrong); return post("extend", dueBody(f), "Đã đổi hạn nộp"); }}>
        {({ form, set }) => <><DueFields value={form} onChange={set} /><p className="text-muted-foreground">Học sinh được báo khi hạn thay đổi.</p></>}
      </EditDialog>
      <EditDialog title="Mở nhận bài lại" open={dialog === "reopen"} onClose={close} start={{ ...dueForm(h), keep: "" }} submit="Mở lại" save={(f) => { const wrong = f.keep ? "" : dueError(f, appNow()); if (wrong) throw new Error(wrong); return post("reopen", f.keep ? {} : { due: dueBody(f) }, "Bài đã nhận bài trở lại"); }}>
        {({ form, set }) => <><label className="flex items-start gap-2"><input type="checkbox" className="mt-0.5 size-4 shrink-0 accent-primary" checked={!!form.keep} onChange={(e) => set({ keep: e.target.checked ? "1" : "" })} />Giữ hạn cũ{h.dueAt && ` (${fmtDateTime(h.dueAt)})`}</label>{!form.keep && <DueFields value={form} onChange={set} />}</>}
      </EditDialog>
      <EditDialog title="Đính chính" open={dialog === "correct"} onClose={close} start={{ note: "" }} submit="Gửi đính chính" check={(f) => ({ note: f.note.trim() ? "" : "Viết nội dung đính chính" })} save={(f) => post("correct", { note: f.note.trim() }, "Đã gửi đính chính")}>
        {(editing) => <><p>Lời đính chính hiện trên đầu đề bài và học sinh được báo. Đề gốc giữ nguyên.</p><EditField editing={editing} name="note" label="Nội dung" multiline required max={1000} /></>}
      </EditDialog>
      <EditDialog title="Lưu thành bài tập mẫu" open={dialog === "template"} onClose={close} start={{ title: "" }} submit="Lưu vào kho" check={(f) => ({ title: f.title.trim() ? "" : "Nhập tên bài" })} save={async (f) => { await api(`${path}/template`, { method: "POST", body: { id: crypto.randomUUID(), title: f.title.trim() } }); say("Đã lưu vào kho"); }}>
        {(editing) => <><p>Chỉ đề và đáp án được chép. Hãy rà lại nếu nội dung có nhắc tên học sinh.</p><EditField editing={editing} name="title" label="Tên bài tập mẫu" required max={160} /></>}
      </EditDialog>
      <ConfirmModal title="Đóng nhận bài?" action="Đóng nhận bài" open={dialog === "close"} pending={pending} error={error} onClose={close} onConfirm={() => void act("close", "Đã đóng nhận bài")}><p>Học sinh không nộp được nữa, trừ bài bạn đã yêu cầu sửa. Bài đã nộp vẫn chấm và trả bình thường.</p></ConfirmModal>
      <ConfirmModal title="Lưu trữ bài này?" action="Lưu trữ" open={dialog === "archive"} pending={pending} error={error} onClose={close} onConfirm={() => void act("archive", "Đã lưu trữ")}><p>Bài chuyển sang mục lưu trữ và không mở lại được. Hai bên vẫn xem được đề, bài nộp và kết quả.</p></ConfirmModal>
      <ConfirmModal title="Mở đáp án cho học sinh?" action="Mở đáp án" open={dialog === "solution"} pending={pending} error={error} onClose={close} onConfirm={() => void act("solution", "Đã mở đáp án")}><p>Học sinh thấy ngay đáp án và lời giải. Từ lúc đó bài không nhận bài nộp, không yêu cầu sửa và không đổi hạn được nữa. Không đóng lại đáp án được.</p></ConfirmModal>
      <ConfirmModal title={planned ? "Xóa bài này?" : "Hủy bài này?"} action={planned ? "Xóa bài" : "Hủy bài"} variant="destructive" open={dialog === "cancel"} pending={pending} error={error} onClose={close}
        onConfirm={() => void run(async () => { await api(`${path}/cancel`, { method: "POST" }); if (planned) return router.push("/tutor/homework?muc=da-giao"); await loaded.reload(); close(); say("Đã hủy bài"); })}>
        <p>{planned ? "Học sinh chưa thấy bài này. Bài bị xóa hẳn và không lấy lại được." : "Học sinh được báo và không cần nộp nữa. Bài đã nộp và kết quả vẫn xem lại được. Không mở lại bài đã hủy được."}</p>
      </ConfirmModal>
    </>
  );
}

function eventText(kind: string, d: Record<string, unknown>): string {
  const at = (v: unknown) => (v ? fmtDateTime(String(v)) : "không có hạn");
  switch (kind) {
    case "CREATED": return "Tạo bài";
    case "SCHEDULED": return `Hẹn giao lúc ${at(d.at)}`;
    case "OPENED": return "Giao bài cho học sinh";
    case "NOT_OPENED": return "Không giao được đúng giờ hẹn. Mở bài để xem và giao lại";
    case "CHANGED": return "Sửa đề bài";
    case "CORRECTED": return `Đính chính: ${d.note}`;
    case "DUE_CHANGED": return d.waiting ? "Hạn nộp chờ lịch mới của buổi học" : `Đổi hạn nộp từ ${at(d.from)} thành ${at(d.to)}`;
    case "CLOSED": return "Đóng nhận bài";
    case "REOPENED": return "Mở nhận bài lại";
    case "CANCELLED": return "Hủy bài";
    case "ARCHIVED": return "Lưu trữ";
    case "SOLUTION_SHOWN": return "Mở đáp án cho học sinh";
    case "REDO_ASKED": return `Yêu cầu sửa lần nộp ${d.no}`;
    case "REDO_WITHDRAWN": return `Rút yêu cầu sửa lần nộp ${d.no}`;
    case "RESULT_CORRECTED": return `Sửa kết quả lần nộp ${d.no}`;
    default: return kind;
  }
}
