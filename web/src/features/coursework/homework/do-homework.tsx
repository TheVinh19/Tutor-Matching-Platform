"use client";
import Link from "next/link";
import { useEffect, useState } from "react";
import { CircleCheck, CloudOff, Loader2, Send } from "lucide-react";
import { ErrorBox, Loading, PageTitle, useAction } from "@/components/common";
import { ConfirmModal } from "@/components/confirm-modal";
import { useToast } from "@/components/toast";
import { Button } from "@/components/ui/button";
import { Textarea } from "@/components/ui/textarea";
import { UrlTabs } from "@/components/url-tabs";
import { useLoad } from "@/hooks/use-load";
import { useNow } from "@/hooks/use-now";
import { useOnReturn } from "@/hooks/use-on-return";
import { useUrlState } from "@/hooks/use-url-state";
import { api, ApiError, fmtDateTime } from "@/lib/api";
import { keep, kept } from "@/lib/keep";
import type { HomeworkDraft, HomeworkQuestion, LearnerHomework, LearnerInfo, LearnerSubmission } from "@/types/api";
import { FileList, FilesField } from "../files/files-field";
import { Discussion } from "../grading/discussion";
import { MyResults } from "../grading/result";
import { draftSync, idPer, keeper, readKept, type DraftState, type Work } from "./draft-sync";
import { Badges, dueText } from "./due-line";
import { Corrections, HomeworkBody, Options, Question, RedoNote, shownToLearner } from "./homework-body";
import { refsOf } from "./homework-form";
import { countWords, deadlineOf, isOpen } from "./homework-state";

/** /learner/homework/{id}: what to do, what came back, and questions about it. */
export function DoHomework({ id, accountId }: { id: string; accountId: string }) {
  const path = `/v1/coursework/homework/${id}`;
  const loaded = useLoad<LearnerHomework>(path);
  const h = loaded.data;
  const open = !!h && h.homework.right !== "NONE";
  const draft = useLoad<HomeworkDraft>(open ? `${path}/draft` : null);
  const now = useNow();
  const { toast, say } = useToast();
  const [no, setNo] = useUrlState<string>("lan", "", (v) => /^\d{1,3}$/.test(v));
  useOnReturn(() => void loaded.reload());
  const back = <Link href="/learner/homework" className="max-md:tap text-sm text-muted-foreground hover:text-primary">← Bài tập của tôi</Link>;
  if (!h) return <>{back}<PageTitle title="Bài tập" />{loaded.error ? <ErrorBox error={loaded.error} onRetry={loaded.reload} /> : <Loading className="h-96" />}</>;
  const row = h.homework;
  const sent = async (s: LearnerSubmission) => {
    await Promise.all([draft.reload(), loaded.reload()]);
    window.history.pushState(null, "", `?tab=ket-qua&lan=${s.no}`);
    say(row.progress === "REDO" ? "Đã nộp bài sửa" : "Đã nộp bài");
  };
  const work = (
    <div className="grid grid-cols-[minmax(0,1fr)] gap-4">
      <Corrections notes={h.notes} />
      {h.redo && <RedoNote redo={h.redo} questions={h.content.questions} />}
      {!open ? <><p className="rounded-xl bg-muted px-4 py-3 text-sm">{closedText(h, now)}</p><div className="rounded-xl border bg-white p-4 md:p-6"><HomeworkBody c={shownToLearner(h.content)} /></div></>
        : draft.data ? <WorkForm key={draft.data.revision} h={h} draft={draft.data} accountId={accountId} now={now} reload={loaded.reload} reloadDraft={draft.reload} onSent={sent} />
          : draft.error ? <ErrorBox error={draft.error} onRetry={draft.reload} /> : <Loading className="h-64" />}
    </div>
  );
  return (
    <>
      {toast}
      {back}
      <PageTitle title={row.title} description={open ? dueText(row) : undefined}><Badges h={row} now={now} /></PageTitle>
      <UrlTabs label="Bài tập" initial={(open && isOpen(row)) || !h.submissions.length ? "lam-bai" : "ket-qua"} tabs={[
        { id: "lam-bai", title: open ? "Làm bài" : "Đề bài", content: work },
        ...(h.submissions.length ? [{ id: "ket-qua", title: "Bài nộp và kết quả", content: <MyResults key={`${h.submissions.length}:${row.progress}:${row.score}`} id={id} lines={[...h.submissions].sort((a, b) => b.no - a.no)} no={Number(no) || row.latestNo} onNo={(n) => setNo(String(n))} /> }] : []),
        { id: "trao-doi", title: row.unread ? `Trao đổi (${row.unread} mới)` : "Trao đổi", content: <Discussion id={id} role="LEARNER" mine={accountId} onRead={() => void loaded.reload()} /> },
      ]} />
    </>
  );
}

function closedText(h: LearnerHomework, now: number): string {
  const { homework: row } = h;
  if (row.status === "CANCELLED") return "Gia sư đã hủy bài này. Bạn không cần nộp nữa.";
  if (h.solutionShown) return "Đáp án đã mở nên bài này không nhận bài nộp nữa.";
  if (row.progress === "GRADING") return "Gia sư đang chấm bài này nên tạm thời chưa nộp lại được.";
  const at = row.progress === "REDO" ? row.redoDueAt : row.dueAt;
  if (at && Date.parse(at) < now && (!row.latestNo || row.progress === "REDO")) return "Đã quá hạn nộp. Phần bạn làm vẫn được giữ. Nhắn gia sư ở phần Trao đổi nếu cần gia hạn.";
  if (row.status !== "OPEN") return "Gia sư đã đóng nhận bài.";
  return h.attemptsLeft <= 0 ? "Bạn đã nộp đủ số lần cho phép." : "Bài này hiện không nhận bài nộp.";
}

function useHomeworkDraft(id: string, accountId: string, draft: HomeworkDraft) {
  const key = `homework:${accountId}:${id}`;
  const [sync] = useState(() => draftSync({
    draft, kept: readKept(kept(key)), keep: keeper(() => kept(key), (work) => keep(key, work ?? {})), show: (s) => setState(s),
    save: (revision, w, signal) => api<HomeworkDraft>(`/v1/coursework/homework/${id}/draft`, { method: "PUT", signal, body: { revision, answers: w.answers, text: w.text, files: refsOf(w.files) } }),
  }));
  const [state, setState] = useState<DraftState>(sync.state);
  useEffect(() => {
    const stop = sync.start();
    window.addEventListener("online", sync.online);
    return () => { stop(); window.removeEventListener("online", sync.online); };
  }, [sync]);
  return { ...state, sync };
}

const Words = ({ text }: { text: string }) => <p className="text-xs text-muted-foreground tabular-nums">{countWords(text)} từ</p>;

function WorkForm({ h, draft, accountId, now, reload, reloadDraft, onSent }: {
  h: LearnerHomework; draft: HomeworkDraft; accountId: string; now: number; reload: () => Promise<void>; reloadDraft: () => Promise<void>; onSent: (s: LearnerSubmission) => Promise<void>;
}) {
  const { homework: row, content: c } = h;
  const { work: w, saving, theirs, revision, sync } = useHomeworkDraft(row.id, accountId, draft);
  const [seen] = useState(h.version);
  const [busy, setBusy] = useState(false);
  const [asking, setAsking] = useState(false);
  const [idOf] = useState(() => idPer());
  const [stale, setStale] = useState("");
  const { pending, error, run } = useAction();
  const info = useLoad<LearnerInfo>("/v1/identity/me/learner-profile").data;
  const edit = (change: (work: Work) => Work) => sync.edit(change);
  const confirm = c.mode === "CONFIRM";
  const typed = c.mode === "TEXT" || c.mode === "BOTH";
  const withFiles = c.mode === "FILE" || c.mode === "BOTH";
  const open = c.questions.filter((q) => q.type === "OPEN").length;
  const answered = c.questions.filter((q) => w.answers[q.id]?.trim()).length;
  // Written before the tutor changed how it is handed in: shown, so that it is the learner who takes it out.
  const oldFiles = withFiles ? [] : w.files;
  const oldTexts = typed ? [] : [...c.questions.filter((q) => q.type === "OPEN").map((q) => w.answers[q.id] ?? ""), w.text].filter((t) => t.trim());
  const misfit = oldFiles.length + oldTexts.length > 0;
  const nothing = !confirm && !answered && !w.text.trim() && !w.files.length;
  const redo = row.right === "REDO";
  const at = deadlineOf(row);
  const late = !!at && Date.parse(at) < now;
  const ask = () => run(async () => { if (await sync.flush()) { setStale(""); setAsking(true); } else throw new Error("Bài làm chưa lưu được lên máy chủ. Kiểm tra kết nối rồi bấm nộp lại"); });
  const submit = () => run(async () => {
    try {
      await onSent(await api<LearnerSubmission>(`/v1/coursework/homework/${row.id}/submissions`, { method: "POST", body: { clientId: idOf(`${revision}:${h.version}`), draftRevision: revision, homeworkVersion: h.version } }));
    } catch (e) {
      if (!(e instanceof ApiError) || e.status !== 409) throw e; // not known to have arrived: pressed again, it is the same submission
      setAsking(false);
      setStale(e.message);
      await reload();
      if (e.code === "DRAFT_CHANGED") await reloadDraft();
    }
  });
  const answer = (q: HomeworkQuestion, no: number) => (
    <Question key={q.id} q={q} no={no} flag={h.redo?.questionIds.includes(q.id) ? "Cần sửa" : undefined}>
      {q.type === "MULTIPLE_CHOICE" ? <Options q={q} chosen={w.answers[q.id]} onPick={(letter) => edit((x) => ({ ...x, answers: { ...x.answers, [q.id]: letter } }))} />
        : typed && <div className="grid gap-1"><Textarea aria-label={`Trả lời câu ${no}`} placeholder="Viết câu trả lời" maxLength={20_000} className="min-h-24" value={w.answers[q.id] ?? ""} onChange={(e) => { const text = e.target.value; edit((x) => ({ ...x, answers: { ...x.answers, [q.id]: text } })); }} /><Words text={w.answers[q.id] ?? ""} /></div>}
    </Question>
  );
  return (
    <div className="grid grid-cols-[minmax(0,1fr)] gap-4">
      {h.version !== seen && <p role="status" className="rounded-xl bg-warning-soft px-4 py-3 text-sm text-warning">Gia sư vừa thay đổi bài này trong lúc bạn làm. Hãy đọc lại đề trước khi nộp. Phần bạn đã làm vẫn được giữ.</p>}
      {theirs && <Conflict mine={w} theirs={theirs} onChoose={sync.choose} />}
      <fieldset disabled={!!theirs || pending} className="contents">
        <div className="grid grid-cols-[minmax(0,1fr)] gap-6 rounded-xl border bg-white p-4 md:p-6">
          <HomeworkBody c={shownToLearner(c)} question={answer} />
          {typed && (!open || !!w.text) && (
            <div className="grid gap-1 text-sm">
              <label htmlFor="homework-text" className="font-medium">Bài làm</label>
              <Textarea id="homework-text" maxLength={20_000} className="min-h-40" value={w.text} onChange={(e) => { const text = e.target.value; edit((x) => ({ ...x, text })); }} />
              <Words text={w.text} />
            </div>
          )}
          {misfit && (
            <div role="alert" className="grid gap-2 rounded-lg bg-warning-soft p-3 text-sm">
              <p className="font-medium text-warning">Gia sư đã đổi cách nộp bài nên phần dưới đây không nộp được nữa. Bỏ phần này rồi nộp bài.</p>
              {oldTexts.length > 0 && <div className="max-h-48 overflow-y-auto whitespace-pre-line wrap-anywhere">{oldTexts.join("\n\n")}</div>}
              <FileList files={oldFiles} />
              <Button size="sm" variant="outline" className="w-fit" onClick={() => edit((x) => ({ files: withFiles ? x.files : [], text: typed ? x.text : "", answers: typed ? x.answers : Object.fromEntries(Object.entries(x.answers).filter(([id]) => c.questions.some((q) => q.id === id && q.type !== "OPEN"))) }))}>Bỏ phần này</Button>
            </div>
          )}
          {withFiles && <FilesField pages label={c.mode === "FILE" ? "Ảnh hoặc tệp bài làm" : "Ảnh hoặc tệp bài làm (tùy chọn)"} max={20} files={w.files} onBusy={setBusy} onChange={(change) => edit((x) => ({ ...x, files: change(x.files) }))}
            hint="Chụp đủ sáng, thẳng trang và xem lại từng ảnh trước khi nộp. JPG, PNG, PDF." />}
        </div>
      </fieldset>
      <div className="sticky bottom-0 z-10 -mx-4 grid gap-2 border-t bg-white px-4 py-3 md:mx-0 md:rounded-t-xl">
        {stale && <p role="alert" className="text-sm text-destructive">{stale}</p>}
        <ErrorBox error={asking ? null : error} />
        <div className="flex flex-wrap max-sm:pr-32 items-center gap-3">
          <Button disabled={nothing || misfit || busy || pending || !!theirs} onClick={() => void ask()}><Send aria-hidden /> {busy ? "Đang gửi tệp…" : confirm ? "Tôi đã làm xong" : redo ? "Nộp bài sửa" : row.latestNo ? "Nộp lại" : "Nộp bài"}</Button>
          <span role="status" className="flex items-center gap-1.5 text-sm text-muted-foreground">
            {saving.kind === "saving" ? <><Loader2 className="size-4 animate-spin" aria-hidden /> Đang lưu</> : saving.kind === "offline" ? <span className="flex items-center gap-1.5 text-warning"><CloudOff className="size-4 shrink-0" aria-hidden /> Mất kết nối, bài đang giữ trên máy này</span>
              : saving.kind === "refused" ? <span className="text-destructive">{saving.message}</span> : saving.at && !theirs ? <><CircleCheck className="size-4 text-success" aria-hidden /> Đã lưu lúc {fmtDateTime(saving.at)}</> : null}
          </span>
          {late && <span className="text-sm text-warning">Đã quá hạn, bài nộp lúc này là nộp muộn</span>}
        </div>
      </div>
      <ConfirmModal title={redo ? "Nộp bài sửa?" : "Nộp bài?"} action={confirm ? "Xác nhận đã làm xong" : "Nộp bài"} open={asking} pending={pending} error={error} onClose={() => setAsking(false)} onConfirm={() => void submit()}>
        <ul className="grid gap-1.5">
          {info?.learnerKind === "CHILD" && info.studentName && <li className="font-medium">Nộp thay cho {info.studentName}</li>}
          {c.questions.length > 0 && <li className={answered < c.questions.length && !w.files.length ? "text-warning" : undefined}>Đã trả lời {answered}/{c.questions.length} câu</li>}
          {withFiles && <li>{w.files.length ? `${w.files.length} ảnh hoặc tệp` : "Không có ảnh hoặc tệp"}</li>}
          <li>{redo ? "Đây là bài sửa theo yêu cầu, không tính vào số lần nộp." : h.attemptsLeft > 1 ? `Sau lần này còn nộp được ${h.attemptsLeft - 1} lần nữa.` : "Đây là lần nộp cuối. Nộp rồi thì không sửa được nữa."}</li>
          {late && <li className="font-medium text-warning">Bài được ghi là nộp muộn, hạn là {fmtDateTime(at)}.</li>}
        </ul>
      </ConfirmModal>
    </div>
  );
}

/** Two pieces of work that went apart. Nothing is joined or thrown away before the learner says which one stays. */
function Conflict({ mine, theirs, onChoose }: { mine: Work; theirs: HomeworkDraft; onChoose: (whose: "mine" | "theirs") => void }) {
  const about = (w: Work) => [Object.values(w.answers).filter((a) => a.trim()).length, w.text.trim(), w.files.length] as const;
  const side = (title: string, w: Work, whose: "mine" | "theirs") => {
    const [answers, text, files] = about(w);
    return (
      <section className="grid grid-cols-[minmax(0,1fr)] content-start gap-2 rounded-lg border bg-white p-3">
        <h3 className="font-semibold text-heading">{title}</h3>
        <p className="text-muted-foreground">{answers} câu đã trả lời, {files} tệp</p>
        <div className="max-h-48 overflow-y-auto whitespace-pre-line wrap-anywhere">{[...Object.values(w.answers).filter((a) => a.trim()), text].filter(Boolean).join("\n\n")}</div>
        <FileList files={w.files} />
        <Button size="sm" variant="outline" className="w-fit" onClick={() => onChoose(whose)}>Giữ bản này</Button>
      </section>
    );
  };
  return (
    <div role="alert" className="grid gap-3 rounded-xl bg-warning-soft p-4 text-sm">
      <p className="font-medium text-warning">Bài này đã được sửa ở một tab hoặc thiết bị khác. Chọn bản bạn muốn giữ, bản còn lại sẽ bị bỏ.</p>
      <div className="grid gap-3 sm:grid-cols-2">{side("Trên máy này", mine, "mine")}{side(`Đã lưu lúc ${fmtDateTime(theirs.savedAt)}`, theirs, "theirs")}</div>
    </div>
  );
}
