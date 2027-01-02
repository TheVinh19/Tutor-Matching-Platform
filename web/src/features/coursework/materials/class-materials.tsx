"use client";
import { useState } from "react";
import { ArrowUpToLine, BookmarkPlus, CalendarSync, Plus, Send, SlidersHorizontal, Undo2 } from "lucide-react";
import { Empty, ErrorBox, Loading, useAction } from "@/components/common";
import { ConfirmModal } from "@/components/confirm-modal";
import { EditDialog } from "@/components/edit-dialog";
import type { RowAction } from "@/components/row-menu";
import { useToast } from "@/components/toast";
import { Button } from "@/components/ui/button";
import type { Role } from "@/features/booking/plan/session-state";
import { useLoad } from "@/hooks/use-load";
import { useOnReturn } from "@/hooks/use-on-return";
import { api, fmtClock } from "@/lib/api";
import { dayText } from "@/lib/week";
import type { LibraryItem, Session, Share } from "@/types/api";
import { canPreview } from "../files/files";
import { ItemPicker } from "../library/item-picker";
import { MaterialList } from "./material-list";
import { releaseText } from "./release-text";
import { LessonSelect, openingBody, openingError, OpeningFields, openingOf, ShareDialog, type Opening } from "./share-dialog";

type Group = { key: string; title: string; shares: Share[] };

/** What belongs to the class first, then lesson by lesson, the latest first. */
function groupsOf(shares: Share[], sessions: readonly Session[]): Group[] {
  const own = shares.filter((s) => s.scope !== "SESSION");
  const byLesson = Map.groupBy(shares.filter((s) => s.scope === "SESSION"), (s) => s.sessionId!);
  const lessons = sessions.filter((s) => byLesson.has(s.id)).sort((a, b) => b.startAt.localeCompare(a.startAt));
  const known = new Set(lessons.map((s) => s.id));
  const others = shares.filter((s) => s.scope === "SESSION" && !known.has(s.sessionId!));
  return [...(own.length ? [{ key: "class", title: "Của cả lớp", shares: own }] : []),
    ...lessons.map((s) => ({ key: s.id, title: `Buổi ${dayText(s.startAt)}, ${fmtClock(s.startAt)}`, shares: byLesson.get(s.id)! })),
    ...(others.length ? [{ key: "others", title: "Các buổi của kỳ khác", shares: others }] : [])];
}

/** sessions: of the period shown. sessionId: only what was given to that lesson. closed: the period takes nothing new. */
export function ClassMaterials({ courseId, planId, name, sessions = [], sessionId, role, closed }: { courseId?: string; planId: string; name: string; sessions?: readonly Session[]; sessionId?: string; role: Role; closed: boolean }) {
  const learner = role === "LEARNER";
  const where = sessionId ? `sessionId=${sessionId}` : `courseId=${courseId}`;
  const loaded = useLoad<Share[]>(`/v1/coursework/${learner ? "materials" : "shares"}?${where}`);
  useOnReturn(() => void loaded.reload());
  const [picking, setPicking] = useState(false);
  const [sharing, setSharing] = useState<LibraryItem[] | null>(null);
  const { toast, say } = useToast();
  const [all, setAll] = useState(false);
  const shares = loaded.data?.filter((s) => all || !s.revokedAt) ?? [];
  const revoked = loaded.data?.filter((s) => s.revokedAt).length ?? 0;
  const reload = loaded.reload;
  const groups = sessionId ? (shares.length ? [{ key: "lesson", title: "", shares }] : []) : groupsOf(shares, sessions);
  return (
    <div className="grid grid-cols-[minmax(0,1fr)] gap-4">
      {toast}
      {!learner && (
        <div className="flex flex-wrap items-center gap-2">
          {!closed && <Button size={sessionId ? "sm" : undefined} variant={sessionId ? "outline" : "default"} onClick={() => setPicking(true)}><Plus aria-hidden /> Thêm tài liệu</Button>}
          {revoked > 0 && <Button size="sm" variant="ghost" aria-pressed={all} onClick={() => setAll(!all)}>{all ? "Ẩn mục đã thu hồi" : `Xem ${revoked} mục đã thu hồi`}</Button>}
        </div>
      )}
      {loaded.error ? <ErrorBox error={loaded.error} onRetry={loaded.reload} /> : !loaded.data ? <Loading className="h-32" /> : !groups.length ? <Empty>{learner ? "Gia sư chưa chia sẻ tài liệu nào." : closed ? "Không có tài liệu nào." : "Chưa có tài liệu. Lấy từ kho hoặc tải tệp mới lên."}</Empty> : (
        <TutorActions reload={reload} planId={planId} say={say}>
          {(actions) => groups.map((g) => (
            <section key={g.key} className="grid grid-cols-[minmax(0,1fr)] gap-2">
              {g.title && <h3 className="text-sm font-semibold text-heading">{g.title}</h3>}
              <MaterialList shares={g.shares} role={role} onChange={reload} actions={learner ? undefined : actions} about={(s) => (s.scope === "PLAN" ? "Theo kỳ" : null)} />
            </section>
          ))}
        </TutorActions>
      )}
      {!learner && (
        <>
          <ItemPicker title="Thêm tài liệu cho lớp" action="Tiếp tục" kinds={["DOC", "LINK"]} classOnly open={picking} onClose={() => setPicking(false)} onPick={setSharing} />
          <ShareDialog items={sharing} to={{ planId, name, sessionId }} onClose={() => setSharing(null)} onDone={async () => { await reload(); say("Đã lưu vào lớp"); }} />
        </>
      )}
    </div>
  );
}

/** The dialogs behind the menu of one material. */
function TutorActions({ reload, planId, say, children }: { reload: () => Promise<void>; planId: string; say: (words: string) => void; children: (actions: (s: Share) => RowAction[]) => React.ReactNode }) {
  const [open, setOpen] = useState<{ what: "opening" | "move" | "revoke"; share: Share } | null>(null);
  const [kept, setKept] = useState<Share | null>(null);
  const { pending, error, run } = useAction();
  const post = (s: Share, what: string, words: string, body?: unknown) => run(async () => { await api(`/v1/coursework/shares/${s.id}/${what}`, { method: "POST", body }); await reload(); say(words); });
  const close = () => setOpen(null);
  const actions = (s: Share): RowAction[] => s.revokedAt ? [] : [
    !s.releasedAt && !s.stoppedReason && { label: "Mở ngay", icon: Send, run: () => void post(s, "release", "Đã mở cho học sinh") },
    !s.stoppedReason && { label: s.releasedAt ? "Đổi quyền tải về" : "Đổi cách mở", icon: SlidersHorizontal, run: () => setOpen({ what: "opening", share: s }) },
    s.latestVersion > s.version && { label: `Cập nhật lên bản ${s.latestVersion}`, icon: ArrowUpToLine, run: () => void post(s, "version", "Lớp đã dùng bản mới") },
    s.scope === "SESSION" && !s.releasedAt && { label: "Chuyển sang buổi khác", icon: CalendarSync, run: () => setOpen({ what: "move", share: s }) },
    !s.inLibrary && kept?.id !== s.id && { label: "Lưu vào kho", icon: BookmarkPlus, run: () => void post(s, "keep", "Đã lưu vào kho", {}).then((ok) => { if (ok) setKept(s); }) },
    { label: s.releasedAt ? "Thu hồi" : "Bỏ khỏi lớp", icon: Undo2, danger: true, run: () => setOpen({ what: "revoke", share: s }) },
  ];
  const s = open?.share;
  return (
    <>
      <ErrorBox error={open ? null : error} />
      {children(actions)}
      <EditDialog<Opening> key={`o${s?.id ?? ""}`} title={s?.releasedAt ? "Đổi quyền tải về" : "Đổi cách mở"} open={open?.what === "opening"} onClose={close} start={s ? openingOf(s) : { mode: "NOW", releaseAt: "", offsetMinutes: 0, canDownload: true }}
        check={(f) => ({ releaseAt: s?.releasedAt ? "" : openingError(f) })}
        save={async (f) => { await api(`/v1/coursework/shares/${s!.id}`, { method: "PATCH", body: s!.releasedAt ? { canDownload: f.canDownload } : openingBody(f) }); await reload(); }}>
        {({ form, set, errors }) => (
          <>
            {s && <p className="text-muted-foreground wrap-anywhere">{s.title} · {releaseText(s)[0]}</p>}
            {s && <OpeningFields scope={s.scope} value={form} onChange={set} onlyDownload={!!s.file && !canPreview(s.file)} fixedMode={!!s.releasedAt} />}
            {errors.releaseAt && <p role="alert" className="text-destructive">{errors.releaseAt}</p>}
          </>
        )}
      </EditDialog>
      <EditDialog key={`m${s?.id ?? ""}`} title="Chuyển sang buổi khác" open={open?.what === "move"} onClose={close} start={{ sessionId: "" }} submit="Chuyển"
        save={async (f) => { await api(`/v1/coursework/shares/${s!.id}/move`, { method: "POST", body: { sessionId: f.sessionId } }); await reload(); say("Đã chuyển buổi"); }}>
        {({ form, set }) => s && <LessonSelect planId={s.planId ?? planId} without={s.sessionId ?? undefined} value={form.sessionId} onChange={(sessionId) => set({ sessionId })} />}
      </EditDialog>
      <ConfirmModal title={s?.releasedAt ? "Thu hồi tài liệu?" : "Bỏ khỏi lớp?"} action={s?.releasedAt ? "Thu hồi" : "Bỏ khỏi lớp"} variant="destructive" open={open?.what === "revoke"} pending={pending} error={error} onClose={close}
        onConfirm={async () => { if (await run(async () => { await api(`/v1/coursework/shares/${s!.id}`, { method: "DELETE" }); await reload(); })) { close(); say("Đã thu hồi"); } }}>
        <p className="wrap-anywhere">{s?.releasedAt ? `Học sinh không mở được “${s.title}” trên Lumi nữa. Tệp đã tải về máy thì không lấy lại được.` : `“${s?.title ?? ""}” không còn trong lớp này. Mục trong kho không đổi.`}</p>
      </ConfirmModal>
    </>
  );
}
