"use client";
import Link from "next/link";
import { useRef, useState } from "react";
import { Menu } from "@base-ui/react/menu";
import { Ban, CalendarSync, ClipboardList, DoorOpen, Ellipsis, FileText, Info, LifeBuoy, Link2, MapPinOff, Repeat, Video, type LucideIcon } from "lucide-react";
import { ErrorBox, Loading, NativeSelect, ReasonForm, StatusBadge, useAction } from "@/components/common";
import { Modal } from "@/components/modal";
import { Button, buttonVariants } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { CHANNEL_LABEL, MODE_LABEL, PARTY_LABEL, SESSION_STATUS } from "@/config/labels";
import { RescheduleBox } from "@/features/booking/reschedule-box";
import { CancelBox, ObligationBox } from "@/features/booking/session-obligation";
import { CaseBox } from "@/features/disputes/case-box";
import { useLoad } from "@/hooks/use-load";
import { api, ApiError, fmtClock, fmtDate, fmtDateTime } from "@/lib/api";
import { appNow } from "@/lib/app-time";
import { cn } from "@/lib/utils";
import { dayOf, dayText, longDayText } from "@/lib/week";
import type { Channel, Session, SessionMove, SessionRoom, SlotChange } from "@/types/api";
import { earlierTimes, pendingChangeOf } from "./schedule";
import { SessionPlace } from "./session-place";
import { ReportBox, ReportForm } from "./session-report";
import { actionsOf, unanswered, UNSETTLED, type Role, type SessionAction } from "./session-state";
import { changeText } from "./slot-change";

export const sessionPath = (id: string, role: Role) => `/${role === "LEARNER" ? "learner" : "tutor"}/sessions/${id}`;

/** Actions that first ask or show something, and the title of that dialog. */
const DIALOG = {
  end: "Kết thúc buổi học", report: "Báo cáo buổi học", dispute: "Phản đối", reportLearner: "Báo học sinh vắng", reportTutor: "Báo gia sư không dạy", arrange: "Xếp lịch mới",
  placeProblem: "Báo vấn đề địa điểm", case: "Vụ việc", link: "Đổi link học", cancel: "Báo bận / hủy buổi", detail: "Chi tiết buổi học",
} as const;
type Dialog = keyof typeof DIALOG;

const item = "flex min-h-9 cursor-default items-center gap-2 rounded-lg px-3 py-2 text-sm text-heading outline-none data-highlighted:bg-muted";
const icon = "size-4 shrink-0";

/**
 * What this role can do with a session: buttons for what matters now, the rest behind "…". bare: only the buttons, where the session has its
 * own row elsewhere. moves, changes: for the old and the asked-for time in the details. onChangeSlot adds the change of the weekly time to the menu.
 * page: on the page of the lesson itself. reportVersion: the report that is read there, so that no newer one is accepted unseen.
 */
export function SessionActions({ session: s, role, now, bare, page, reportVersion, moves = [], changes = [], onChange, onChangeSlot }: {
  session: Session; role: Role; now: number; bare?: boolean; page?: boolean; reportVersion?: number; moves?: SessionMove[]; changes?: SlotChange[]; onChange: () => void; onChangeSlot?: (s: Session) => void;
}) {
  const { pending, error, run } = useAction();
  const [dialog, setDialog] = useState<Dialog | null>(null);
  const area = useRef<HTMLDivElement>(null);
  const trigger = useRef<HTMLButtonElement>(null);
  const { main, more } = actionsOf(s, role, now);
  const post = async (action: string, body?: unknown) => { await api(`/v1/bookings/sessions/${s.id}/${action}`, { method: "POST", body }); onChange(); };
  // The report this person has in front of them; where there is none to read yet, 0. undefined: one exists that they have not read here.
  const read = reportVersion ?? (s.reportedMinutes === null ? 0 : undefined);
  const confirm = () => run(async () => {
    try { await post(`confirm?reportVersion=${read}`); } catch (e) {
      if (e instanceof ApiError && e.status === 409) onChange(); // changed meanwhile: show what is there now, beside the message
      throw e;
    }
  });
  const close = () => setDialog(null);
  // Done, by this person or meanwhile by the other side: the action is gone, and its dialog with it.
  const open = dialog !== null && [...main, ...more].includes(dialog) ? dialog : null;
  const which = `buổi ${dayText(s.startAt)}, ${fmtClock(s.startAt)}`;
  const support = `/${role === "LEARNER" ? "learner" : "tutor"}/support?plan=${s.planId}&session=${s.id}`;

  const button = (a: SessionAction) => {
    switch (a) {
      case "join":
        return <a key={a} href={s.meetLink!} target="_blank" rel="noreferrer" className={buttonVariants({ size: "sm" })}><Video aria-hidden /> Vào lớp học</a>;
      case "start":
        return <Button key={a} size="sm" variant={main.includes("join") ? "outline" : "default"} disabled={pending} onClick={() => run(() => post("start"))}>Bắt đầu buổi học</Button>;
      case "end":
        return <Button key={a} size="sm" variant={main.includes("join") ? "outline" : "default"} disabled={pending} onClick={() => setDialog("end")}>Kết thúc buổi học</Button>;
      case "confirm":
        if (read === undefined && !page) return <Link key={a} href={sessionPath(s.id, role)} className={buttonVariants({ size: "sm" })}>Đọc báo cáo và xác nhận</Link>;
        return <Button key={a} size="sm" disabled={pending || read === undefined} onClick={() => void confirm()}>Xác nhận đã học</Button>;
      case "agreeAbsent":
        return <Button key={a} size="sm" variant="outline" disabled={pending} onClick={() => run(() => post("confirm"))}>Đồng ý đã vắng</Button>;
      case "dispute":
        return <Button key={a} size="sm" variant="destructive" onClick={() => setDialog("dispute")}>Phản đối</Button>;
      case "reportLearner":
      case "reportTutor":
        return <Button key={a} size="sm" variant="destructive" onClick={() => setDialog(a)}>{DIALOG[a]}</Button>;
      case "arrange":
        return <Button key={a} size="sm" onClick={() => setDialog("arrange")}>{s.status === "LOCKED" ? "Đóng phạt hoặc bỏ buổi" : role === "TUTOR" ? "Chọn ca" : "Xếp lịch mới"}</Button>;
      case "case":
        return <Button key={a} size="sm" variant="outline" onClick={() => setDialog("case")}>{role === "TUTOR" ? "Xem và nộp bằng chứng" : "Xem vụ việc"}</Button>;
      case "report":
        return <Button key={a} size="sm" onClick={() => setDialog("report")}>Nộp báo cáo</Button>;
      case "support":
        return <Link key={a} href={support} className={buttonVariants({ size: "sm", variant: "outline" })}><LifeBuoy aria-hidden /> Liên hệ hỗ trợ</Link>;
      default:
        return null;
    }
  };
  const opens = (a: Dialog, Icon: LucideIcon, label: string, danger = false) => (
    <Menu.Item key={a} className={cn(item, danger && "text-destructive")} onClick={() => setDialog(a)}><Icon className={icon} aria-hidden /> {label}</Menu.Item>
  );
  const entry = (a: SessionAction) => {
    switch (a) {
      case "detail": return opens(a, Info, "Xem chi tiết buổi");
      case "report": return opens(a, ClipboardList, "Báo cáo buổi học");
      case "case": return opens(a, FileText, "Vụ việc và bằng chứng");
      case "arrange": return opens(a, CalendarSync, "Lịch mới của buổi");
      case "link": return opens(a, Link2, s.meetLink ? "Đổi link học" : "Thêm link học");
      case "placeProblem": return opens(a, MapPinOff, "Báo vấn đề địa điểm", true);
      case "cancel": return opens(a, Ban, "Báo bận / hủy buổi", true);
      case "support": return <Menu.LinkItem key={a} className={item} render={<Link href={support} />}><LifeBuoy className={icon} aria-hidden /> Hỗ trợ về buổi này</Menu.LinkItem>;
      default: return null;
    }
  };

  return (
    <div ref={area} className="grid min-w-0 gap-2">
      <div className="flex flex-wrap items-center gap-2">
        {main.map(button)}
        {!bare && (
          <Menu.Root>
            <Menu.Trigger ref={trigger} aria-label={`Thao tác khác với ${which}`}
              className="flex size-9 shrink-0 items-center justify-center rounded-lg text-heading outline-none hover:bg-muted focus-visible:ring-2 focus-visible:ring-ring data-popup-open:bg-muted">
              <Ellipsis className="size-5" aria-hidden />
            </Menu.Trigger>
            <Menu.Portal>
              <Menu.Positioner sideOffset={4} align="end" className="z-50">
                <Menu.Popup className="min-w-52 rounded-xl border bg-popover p-1 shadow-[0_12px_40px_rgb(29_59_83/0.12)] outline-none">
                  {!page && <Menu.LinkItem className={item} render={<Link href={sessionPath(s.id, role)} />}><DoorOpen className={icon} aria-hidden /> Mở buổi học</Menu.LinkItem>}
                  {more.filter((a) => a !== "cancel" && a !== "support").map(entry)}
                  {onChangeSlot && s.status === "SCHEDULED" && now < new Date(s.startAt).getTime() && (
                    <Menu.Item className={item} onClick={() => onChangeSlot(s)}><Repeat className={icon} aria-hidden /> Đổi giờ học hằng tuần</Menu.Item>
                  )}
                  {more.filter((a) => a === "cancel" || a === "support").map(entry)}
                </Menu.Popup>
              </Menu.Positioner>
            </Menu.Portal>
          </Menu.Root>
        )}
      </div>
      <ErrorBox error={error} />
      <Modal title={open === "link" && !s.meetLink ? "Thêm link học" : open ? DIALOG[open] : ""} open={open !== null} onClose={close} wide={open === "arrange" || open === "case"}
        focusAfter={() => (trigger.current?.isConnected ? trigger.current : area.current?.querySelector("button") ?? null)}>
        <div className="grid grid-cols-[minmax(0,1fr)] gap-3">
          {open !== "detail" && <p className="text-sm text-muted-foreground">{longDayText(s.startAt)} · {fmtClock(s.startAt)} – {fmtClock(s.endAt)}</p>}
          {open === "end" && <EndSession session={s} post={post} onClose={close} />}
          {open === "report" && <ReportBox session={s} role={role} onChange={onChange} />}
          {open === "dispute" && <ReasonForm variant="destructive" submit="Gửi phản đối" placeholder={s.status === "LEARNER_ABSENT_PENDING" ? "Vì sao bạn không đồng ý bị ghi vắng?" : "Vì sao bạn phản đối buổi này?"} onSubmit={(reason) => post("dispute", { reason })} onClose={close} />}
          {open === "reportLearner" && <AbsentReport session={s} now={now} onSubmit={(body) => post("learner-absent", body)} onClose={close} />}
          {open === "reportTutor" && <ReasonForm variant="destructive" submit="Gửi báo cáo" placeholder="Gia sư chưa vào lớp, bạn đã liên hệ thế nào?" onSubmit={(reason) => post("tutor-absent", { reason })} onClose={close} />}
          {open === "placeProblem" && <PlaceProblem session={s} now={now} onSubmit={(body) => post("place-problem", body)} onClose={close} />}
          {open === "cancel" && (role === "LEARNER" ? <CancelBox session={s} onDone={() => { close(); onChange(); }} onClose={close} /> : (
            <>
              <p className="rounded-md bg-warning-soft p-3 text-sm text-warning">Học viên được báo ngay để xếp lịch khác. Sau 24 giờ không có lịch mới thì buổi bị hủy và hoàn tiền.</p>
              <ReasonForm variant="destructive" submit="Báo bận / hủy buổi" cancel="Giữ buổi học" placeholder="Lý do báo bận" onSubmit={(reason) => post("cancel", { reason })} onClose={close} />
            </>
          ))}
          {open === "arrange" && (s.status === "CANCEL_REPORTED" ? (
            <>
              {s.cancelDeadline && <p className="text-sm">Cần xếp lịch mới trước {fmtDateTime(s.cancelDeadline)}, nếu không buổi sẽ bị hủy và hoàn tiền.</p>}
              <RescheduleBox session={s} role={role} onDone={onChange} />
            </>
          ) : <ObligationBox session={s} role={role} onChange={onChange} />)}
          {open === "case" && <CaseBox path={`/v1/bookings/sessions/${s.id}/case`} viewer={role} onChange={onChange} />}
          {open === "link" && <MeetLink session={s} onDone={() => { close(); onChange(); }} onClose={close} />}
          {open === "detail" && <SessionInfo session={s} role={role} now={now} moves={moves} changes={changes} />}
        </div>
      </Modal>
    </div>
  );
}

/** The report goes with it; only a lesson that ran its full time can be ended now and reported later. */
function EndSession({ session: s, post, onClose }: { session: Session; post: (action: string, body?: unknown) => Promise<void>; onClose: () => void }) {
  const [early] = useState(() => appNow() < new Date(s.endAt).getTime());
  return (
    <ReportForm session={s} early={early} submit="Kết thúc buổi học" onClose={onClose} onLater={early ? undefined : () => post("complete")}
      onSubmit={(report, by) => post("complete", { report, ...(early && { earlyEndBy: by, earlyEndNote: report.lengthNote }) })} />
  );
}

/** P11: without how and when the tutor tried to reach the learner, the absence is never confirmed by itself. */
function AbsentReport(props: Omit<React.ComponentProps<typeof AbsentForm>, "room">) {
  const { data, error } = useLoad<SessionRoom>(`/v1/bookings/sessions/${props.session.id}/attendance`);
  return data || error ? <AbsentForm {...props} room={data} /> : <Loading />; // without the notes it is filled in by hand
}

/** Starts from the tutor's last note of a call or a message. */
function AbsentForm({ session: s, now, room, onSubmit, onClose }: { room: SessionRoom | null; session: Session; now: number; onSubmit: (body: { reason: string; contactChannel: Channel; contactedAt: string }) => Promise<unknown>; onClose: () => void }) {
  const [last] = useState(() => room?.contacts.filter((c) => c.party === "TUTOR").sort((a, b) => b.at.localeCompare(a.at))[0]);
  const [channel, setChannel] = useState<Channel>(last?.channel ?? "PHONE");
  const [time, setTime] = useState(fmtClock(last?.at ?? new Date(now).toISOString()));
  return (
    <>
      <div className="grid gap-3 sm:grid-cols-2">
        <label className="grid gap-1.5 text-sm font-medium">Đã liên hệ học viên qua
          <NativeSelect value={channel} onChange={(e) => setChannel(e.target.value as Channel)}>
            {(Object.keys(CHANNEL_LABEL) as Channel[]).map((k) => <option key={k} value={k}>{CHANNEL_LABEL[k]}</option>)}
          </NativeSelect>
        </label>
        <label className="grid gap-1.5 text-sm font-medium">Lúc
          <Input type="time" required value={time} onChange={(e) => setTime(e.target.value)} />
        </label>
      </div>
      <ReasonForm variant="destructive" submit="Báo vắng" placeholder="Học viên trả lời thế nào, hoặc không trả lời?" onSubmit={(reason) => onSubmit({ reason, contactChannel: channel, contactedAt: `${dayOf(s.startAt)}T${time || "00:00"}:00+07:00` })} onClose={onClose} />
    </>
  );
}

/** AT01. Not found: like an absence, only after the tutor started the lesson and waited; the backend counts from the later of the two. */
function PlaceProblem({ session: s, now, onSubmit, onClose }: { session: Session; now: number; onSubmit: (body: { problem: string; note: string }) => Promise<unknown>; onClose: () => void }) {
  const [problem, setProblem] = useState<"NOT_FOUND" | "UNSAFE">("UNSAFE");
  const from = s.startedAt && Math.max(Date.parse(s.startedAt), Date.parse(s.startAt));
  const waited = !!from && now >= from + 15 * 60_000;
  return (
    <>
      <div className="flex flex-wrap gap-2" role="group" aria-label="Vấn đề">
        <Button size="sm" variant={problem === "UNSAFE" ? "default" : "outline"} aria-pressed={problem === "UNSAFE"} onClick={() => setProblem("UNSAFE")}>Nơi học không an toàn</Button>
        <Button size="sm" disabled={!waited} variant={problem === "NOT_FOUND" ? "default" : "outline"} aria-pressed={problem === "NOT_FOUND"} onClick={() => setProblem("NOT_FOUND")}>Không tìm được địa chỉ</Button>
      </div>
      {!waited && <p className="text-sm text-muted-foreground">Không tìm được địa chỉ: gọi cho học viên, bấm bắt đầu buổi học và chờ đủ 15 phút rồi báo.</p>}
      <p className="text-sm">Lumi giữ tiền buổi học và xem xét. Chưa ai bị phạt khi chưa có kết luận.</p>
      <ReasonForm variant="destructive" submit="Gửi báo cáo" placeholder="Chuyện gì đã xảy ra, bạn đã liên hệ học viên thế nào?" onSubmit={(note) => onSubmit({ problem, note })} onClose={onClose} />
    </>
  );
}

export function MeetLink({ session: s, onDone, onClose }: { session: Session; onDone: () => void; onClose?: () => void }) {
  const [link, setLink] = useState(s.meetLink ?? "");
  const { pending, error, run } = useAction();
  return (
    <form className="grid gap-3" onSubmit={(e) => {
      e.preventDefault();
      void run(async () => { await api(`/v1/bookings/sessions/${s.id}/meet-link`, { method: "PUT", body: { meetLink: link } }); onDone(); });
    }}>
      <Input type="url" aria-label="Link học" required pattern="https://.*" placeholder="https://meet.google.com/..." value={link} onChange={(e) => setLink(e.target.value)} />
      <ErrorBox error={error} />
      <div className="flex gap-2">
        <Button size="sm" type="submit" disabled={pending}>{pending ? "Đang lưu…" : "Lưu"}</Button>
        {onClose && <Button size="sm" type="button" variant="ghost" onClick={onClose}>Hủy</Button>}
      </div>
    </form>
  );
}

/** Everything on record about one session. narrow: in a side column, so names stand above their values. */
export function SessionInfo({ session: s, role, now, moves, changes, narrow }: { session: Session; role: Role; now: number; moves: SessionMove[]; changes: SlotChange[]; narrow?: boolean }) {
  const waiting = UNSETTLED.includes(s.status); // the time on record no longer stands
  const earlier = earlierTimes(s.id, moves);
  const change = pendingChangeOf(s, changes, now);
  const time = `${longDayText(s.startAt)}, ${fmtClock(s.startAt)} – ${fmtClock(s.endAt)}`;
  const rows: [string, React.ReactNode][] = [["Trạng thái", <StatusBadge key="s" value={SESSION_STATUS[s.status]} />]];
  if (waiting) {
    rows.push(["Lịch mới", s.offerFrom && s.status !== "LOCKED"
      ? `Chưa có. Đang chờ ${role === "TUTOR" ? "bạn" : "gia sư"} chọn ca trong lịch học viên gửi${s.offerTo ? ` (${fmtDate(s.offerFrom)} – ${fmtDate(s.offerTo)})` : ""}.` : "Chưa có."]);
  } else rows.push([earlier.length ? "Lịch mới" : "Thời gian", <span key="t" className="font-semibold text-heading">{time}</span>]);
  if (waiting || earlier.length) {
    rows.push(["Lịch cũ", (
      <ul key="o" className="grid gap-0.5 text-muted-foreground">
        {waiting && <li>{time}</li>}
        {earlier.map((m) => <li key={m.movedAt}>{longDayText(m.fromStart)}, {fmtClock(m.fromStart)} (đổi lúc {fmtDateTime(m.movedAt)})</li>)}
      </ul>
    )]);
  }
  if (change) rows.push(["Đề nghị đổi giờ", `${changeText(change)}. ${change.status === "PENDING" ? "Đang chờ trả lời" : "Đang chờ đóng phần chênh"}, buổi này vẫn giữ giờ hiện tại.`]);
  rows.push(["Hình thức", MODE_LABEL[s.mode]]);
  if (s.mode === "OFFLINE") rows.push(["Địa điểm", <SessionPlace key="p" session={s} />]);
  if (s.startedAt) rows.push(["Bắt đầu lúc", <>{fmtClock(s.startedAt)}{s.lateMinutes && <span className="font-medium text-destructive"> · muộn {s.lateMinutes} phút</span>}</>]);
  if (s.startedAt && s.status === "IN_PROGRESS") rows.push(["Đã trôi qua", `${Math.max(0, Math.floor((now - Date.parse(s.startedAt)) / 60_000))} phút từ khi gia sư bấm bắt đầu`]);
  if (s.completedAt) rows.push(["Kết thúc lúc", fmtClock(s.completedAt)]);
  if (s.reportedMinutes !== null) rows.push(["Thực học", `${s.reportedMinutes} phút theo báo cáo của gia sư`]);
  if (s.status === "PARTIAL_REFUND") rows.push(["Hoàn một phần", `${s.refundMinutes} phút thiếu được hoàn theo giá buổi`]);
  if (s.earlyEndBy) rows.push(["Kết thúc sớm", `${PARTY_LABEL[s.earlyEndBy]} muốn nghỉ: ${s.earlyEndNote}`]);
  if (s.absentNote) rows.push(["Báo vắng", s.absentNote]);
  if (s.status === "LEARNER_ABSENT_PENDING" && s.absentDeadline) {
    rows.push(["Hạn phản đối", `${fmtDateTime(s.absentDeadline)} (quá hạn coi như đồng ý). Nếu vắng, buổi bị tạm khóa: đóng phạt 50% giá buổi để xếp lịch khác, hoặc bỏ buổi.`]);
  }
  if (s.cancelReason) rows.push(["Lý do báo bận/hủy", s.cancelReason]);
  if (s.status === "CANCEL_REPORTED" && s.cancelDeadline) rows.push(["Hạn xếp lịch mới", `${fmtDateTime(s.cancelDeadline)}. Quá hạn thì buổi bị hủy và hoàn tiền.`]);
  if (s.disputeReason) rows.push(["Lý do phản đối", s.disputeReason]);
  if (s.status === "COMPLETED_PENDING_CONFIRM" && s.confirmDeadline) rows.push(["Hạn xác nhận", `${fmtDateTime(s.confirmDeadline)}. ${unanswered(s)}`]);
  if (["COMPLETED_PENDING_CONFIRM", "LEARNER_ABSENT_PENDING"].includes(s.status) && !(s.confirmDeadline ?? s.absentDeadline) && !s.checking) {
    rows.push(["Hạn trả lời", role === "LEARNER" ? "24 giờ, tính từ khi thông báo được gửi tới bạn." : "24 giờ, tính từ khi học viên nhận được thông báo."]);
  }
  if (s.checking) rows.push(["Xác minh", "Quản trị viên đang xem buổi này. Tiền buổi học tạm giữ tới khi xem xong."]);
  if (s.confirmedAt) rows.push(["Xác nhận lúc", `${fmtDateTime(s.confirmedAt)}${s.autoConfirmed ? " (tự xác nhận sau 24 giờ)" : ""}`]);
  return (
    <>
      <dl className={cn("grid gap-x-4 gap-y-2 text-sm", narrow ? "[&_dt]:-mb-1.5" : "sm:grid-cols-[150px_minmax(0,1fr)]")}>
        {rows.map(([name, value]) => <div key={name} className="contents"><dt className="text-muted-foreground">{name}</dt><dd className="break-words">{value}</dd></div>)}
      </dl>
      {s.status === "FORFEITED" && (
        <p className="text-sm text-muted-foreground">{role === "LEARNER" ? "Buổi đã mất, không hoàn tiền. Không đồng ý thì liên hệ hỗ trợ để được xem lại." : "Học viên không học bù buổi này. Bạn được trả như buổi học viên vắng."}</p>
      )}
    </>
  );
}
