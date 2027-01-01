"use client";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { useEffect, useEffectEvent, useState } from "react";
import { Video } from "lucide-react";
import { Avatar } from "@/components/avatar";
import { ErrorBox, ReasonAction, Skeleton, StatusBadge, useAction } from "@/components/common";
import { Button, buttonVariants } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { Textarea } from "@/components/ui/textarea";
import { MODE_LABEL, TRIAL_STATUS } from "@/config/labels";
import { PlaceText } from "@/features/booking/plan/session-place";
import type { Role } from "@/features/booking/plan/session-state";
import { bookingPath } from "@/features/identity/auth-flow";
import { useCatalog } from "@/features/tutors/catalog";
import { useLoad } from "@/hooks/use-load";
import { useNow } from "@/hooks/use-now";
import { useOnReturn } from "@/hooks/use-on-return";
import { api, fmtClock, fmtDateTime, mediaSrc } from "@/lib/api";
import { longDayText } from "@/lib/week";
import type { PlanContact, Trial } from "@/types/api";
import { trialPerson } from "./trial-list";

/** What this person has to know or do now. */
function guide(t: Trial, role: Role, over: boolean): string {
  const learner = role === "LEARNER";
  switch (t.status) {
    case "REQUESTED": return learner ? `Chờ gia sư trả lời trước ${fmtDateTime(t.expiresAt)}. Giờ này chưa được giữ.` : `Trả lời trước ${fmtDateTime(t.expiresAt)}. Nhận thì giờ này được giữ trong lịch của bạn.`;
    case "ACCEPTED": return over ? "Đã hết giờ học thử." : "Giờ học đã được giữ cho hai bên. Bên nào cũng hủy được trước giờ học.";
    case "DECLINED": return learner ? "Gia sư không nhận. Yêu cầu này không tính vào số lần học thử của bạn." : "Bạn đã từ chối yêu cầu này.";
    case "CANCELLED": return "Buổi học thử không diễn ra nữa.";
    case "EXPIRED": return learner ? "Gia sư không trả lời kịp. Yêu cầu này không tính vào số lần học thử của bạn." : "Yêu cầu đã hết hạn trả lời.";
    case "DONE": return learner ? "Gửi phản hồi riêng cho gia sư, rồi chọn học tiếp hoặc dừng." : "Gửi phản hồi riêng cho học sinh.";
  }
}

/** /learner/trials/{id}, /tutor/trials/{id} */
export function TrialView({ id, role }: { id: string; role: Role }) {
  const { data: t, error, reload } = useLoad<Trial>(`/v1/bookings/trials/${id}`);
  const { subjectLevel } = useCatalog();
  const now = useNow();
  const router = useRouter();
  const act = useAction();
  const ask = useEffectEvent(() => { if (t && (t.status === "REQUESTED" || t.status === "ACCEPTED") && document.visibilityState === "visible") void reload(); });
  useEffect(() => ask(), [now]);
  useOnReturn(() => void reload());
  if (!t) return <><h1 className="sr-only">Buổi học thử</h1>{error ? <ErrorBox error={error} onRetry={() => void reload()} /> : <div role="status"><span className="sr-only">Đang tải…</span><Skeleton className="h-64" /></div>}</>;

  const learner = role === "LEARNER";
  const base = learner ? "/learner" : "/tutor";
  const over = now >= Date.parse(t.endAt);
  const begun = now >= Date.parse(t.startAt);
  const done = t.status === "DONE" || (t.status === "ACCEPTED" && over);
  const meeting = t.status === "ACCEPTED" && !over;
  const post = async (path: string, body?: unknown) => { await api(`/v1/bookings/trials/${id}/${path}`, { method: "POST", body }); await reload(); };
  const choose = (choice: "CONTINUE" | "STOP") => act.run(async () => { await post("choice", { choice }); if (choice === "CONTINUE") router.push(bookingPath(t.tutorId)); });
  const facts: [string, React.ReactNode][] = [["Hình thức", MODE_LABEL[t.mode]]];
  if (t.ward) facts.push(["Địa điểm", <PlaceText key="p" place={{ address: t.address, ward: t.ward, province: t.province!, km: t.km }} />]);
  if (t.student) {
    facts.push(["Học sinh", `${trialPerson(t) || "Chưa có tên"}${t.student.grade ? `, lớp ${t.student.grade}` : ""}`]);
    if (t.student.kind === "CHILD" && t.partnerName) facts.push(["Phụ huynh", t.partnerName]);
    if (t.student.goal) facts.push(["Mục tiêu", t.student.goal]);
  }
  if (t.note) facts.push(["Lời nhắn", t.note]);
  if (t.reason) facts.push(["Lý do", t.reason]);

  return (
    <div className="grid grid-cols-[minmax(0,1fr)] gap-6">
      <div>
        <Link href={`${base}/requests?tab=hoc-thu`} className="max-md:tap text-sm text-muted-foreground hover:text-primary">← Học thử</Link>
        <div className="mt-2 flex items-start gap-3">
          <Avatar name={trialPerson(t)} src={mediaSrc(t.partnerAvatarUrl)} className="size-12" />
          <div className="min-w-0">
            <div className="flex flex-wrap items-center gap-x-3 gap-y-1">
              <h1 className="text-2xl font-bold tracking-tight text-heading wrap-anywhere">Học thử {subjectLevel(t)}</h1>
              <StatusBadge value={!learner && t.status === "REQUESTED" ? ["Chờ bạn trả lời", "warning"] : TRIAL_STATUS[t.status]} />
            </div>
            <p className="mt-0.5 font-medium">{longDayText(t.startAt)}, <span className="tabular-nums">{fmtClock(t.startAt)} – {fmtClock(t.endAt)}</span></p>
            <p className="text-sm text-muted-foreground wrap-anywhere">{learner ? <>Gia sư <Link href={`/tutors/${t.tutorId}`} className="font-medium text-foreground hover:text-primary hover:underline">{t.partnerName ?? "của bạn"}</Link></> : `Học sinh: ${trialPerson(t) || "chưa có tên"}`}</p>
          </div>
        </div>
      </div>
      {error && <ErrorBox error={error} onRetry={() => void reload()} />}
      <div className="grid grid-cols-[minmax(0,1fr)] gap-6 lg:grid-cols-[minmax(0,1fr)_320px]">
        <div className="grid grid-cols-[minmax(0,1fr)] content-start gap-6">
          <Card className="ring-primary/40">
            <CardHeader><CardTitle><h2>{done ? "Sau buổi học thử" : "Việc cần làm"}</h2></CardTitle></CardHeader>
            <CardContent className="grid gap-4 text-sm">
              <p>{guide(t, role, over)}</p>
              {!learner && t.status === "REQUESTED" && <Accept online={t.mode === "ONLINE"} onSubmit={(meetLink) => post("accept", { meetLink })} />}
              {meeting && t.mode === "ONLINE" && (t.meetLink
                ? <a href={t.meetLink} target="_blank" rel="noreferrer" className={buttonVariants({ className: "w-fit" })}><Video aria-hidden /> Vào lớp học</a>
                : <p className="font-medium text-warning">{learner ? "Gia sư chưa thêm link học." : "Chưa có link học. Thêm link để học sinh vào lớp."}</p>)}
              {meeting && !learner && t.mode === "ONLINE" && <LinkForm key={t.meetLink} link={t.meetLink} onSubmit={async (meetLink) => { await api(`/v1/bookings/trials/${id}/meet-link`, { method: "PUT", body: { meetLink } }); await reload(); }} />}
              <div className="flex flex-wrap gap-2 empty:hidden">
                {!learner && t.status === "REQUESTED" && <ReasonAction label="Từ chối" placeholder="Lý do, học sinh đọc được" onSubmit={(reason) => post("decline", { reason })} />}
                {!begun && (t.status === "ACCEPTED" || (learner && t.status === "REQUESTED")) && (
                  <ReasonAction label={t.status === "REQUESTED" ? "Rút yêu cầu" : "Hủy buổi học thử"} variant="destructive"
                    placeholder={learner && t.status === "ACCEPTED" ? "Lý do. Hủy lúc này vẫn tính là đã dùng lượt học thử" : "Lý do, bên kia đọc được"} onSubmit={async (reason) => {
                      try { await post("cancel", { reason, expectedStatus: t.status }); } catch (e) { await reload(); throw e; } // accepted meanwhile: that has another price
                    }} />
                )}
              </div>
              {done && learner && (t.choice
                ? <p className="font-medium">{t.choice === "STOP" ? "Bạn đã chọn dừng ở đây." : "Bạn đã chọn học tiếp."} {t.choice === "CONTINUE" && <Link href={bookingPath(t.tutorId)} className="text-primary hover:underline">Mở đăng ký học chính thức</Link>}</p>
                : (
                  <div className="grid gap-2">
                    <div className="flex flex-wrap gap-2">
                      <Button disabled={act.pending} onClick={() => void choose("CONTINUE")}>Đăng ký học chính thức</Button>
                      <Button variant="outline" disabled={act.pending} onClick={() => void choose("STOP")}>Dừng ở đây</Button>
                    </div>
                    <p className="text-muted-foreground">Đăng ký mở đơn đặt lịch bình thường để bạn xem giá và chọn lịch. Chưa có gì được đặt hay tính tiền.</p>
                  </div>
                ))}
              <ErrorBox error={act.error} />
            </CardContent>
          </Card>
          {done && <Feedback trial={t} learner={learner} onSubmit={(text) => post("feedback", { text })} />}
        </div>
        <div className="grid grid-cols-[minmax(0,1fr)] content-start gap-4">
          <Card>
            <CardHeader><CardTitle><h2>Chi tiết</h2></CardTitle></CardHeader>
            <CardContent>
              <dl className="grid gap-2 text-sm">{facts.map(([name, value]) => <div key={name}><dt className="text-muted-foreground">{name}</dt><dd className="wrap-anywhere">{value}</dd></div>)}</dl>
            </CardContent>
          </Card>
          {meeting && <Phone id={id} learner={learner} />}
        </div>
      </div>
    </div>
  );
}

function Accept({ online, onSubmit }: { online: boolean; onSubmit: (link: string | null) => Promise<void> }) {
  const [link, setLink] = useState("");
  const { pending, error, run } = useAction();
  return (
    <form className="grid gap-3" onSubmit={(e) => { e.preventDefault(); void run(() => onSubmit(link || null)); }}>
      {online && <label className="grid gap-1.5 font-medium">Link học online (có thể thêm sau)<Input type="url" pattern="https://.*" maxLength={500} placeholder="https://meet.google.com/..." value={link} onChange={(e) => setLink(e.target.value)} /></label>}
      <ErrorBox error={error} />
      <Button type="submit" className="w-fit" disabled={pending}>{pending ? "Đang gửi…" : "Nhận buổi học thử"}</Button>
    </form>
  );
}

function LinkForm({ link: now, onSubmit }: { link: string | null; onSubmit: (link: string) => Promise<void> }) {
  const [link, setLink] = useState(now ?? "");
  const { pending, error, run } = useAction();
  return (
    <form className="grid gap-2" onSubmit={(e) => { e.preventDefault(); void run(() => onSubmit(link)); }}>
      <label className="grid gap-1.5 font-medium">Link học<Input type="url" required pattern="https://.*" maxLength={500} placeholder="https://meet.google.com/..." value={link} onChange={(e) => setLink(e.target.value)} /></label>
      <ErrorBox error={error} />
      <Button type="submit" size="sm" variant="outline" className="w-fit" disabled={pending || link === now}>{pending ? "Đang lưu…" : "Lưu link"}</Button>
    </form>
  );
}

function Phone({ id, learner }: { id: string; learner: boolean }) {
  const { data, error } = useLoad<PlanContact>(`/v1/bookings/trials/${id}/contact`);
  const phone = learner ? data?.tutorPhone : data?.learnerPhone;
  return (
    <Card>
      <CardHeader><CardTitle><h2>Liên hệ</h2></CardTitle></CardHeader>
      <CardContent className="text-sm">
        <ErrorBox error={error} />
        {data && <p>{learner ? "SĐT gia sư" : "SĐT người thuê"}: {phone ? <a className="font-medium text-primary hover:underline" href={`tel:${phone}`}>{phone}</a> : <span className="text-muted-foreground">chưa cập nhật</span>}</p>}
      </CardContent>
    </Card>
  );
}

/** Only the two read it. */
function Feedback({ trial: t, learner, onSubmit }: { trial: Trial; learner: boolean; onSubmit: (text: string) => Promise<void> }) {
  const mine = learner ? t.learnerFeedback : t.tutorFeedback;
  const theirs = learner ? t.tutorFeedback : t.learnerFeedback;
  const [text, setText] = useState(mine ?? "");
  const { pending, error, run } = useAction();
  return (
    <Card>
      <CardHeader><CardTitle><h2>Phản hồi riêng</h2></CardTitle></CardHeader>
      <CardContent className="grid gap-4 text-sm">
        {theirs && <div><p className="text-muted-foreground">{learner ? "Gia sư viết" : "Học sinh viết"}</p><p className="whitespace-pre-line wrap-anywhere">{theirs}</p></div>}
        <form className="grid gap-2" onSubmit={(e) => { e.preventDefault(); void run(() => onSubmit(text.trim())); }}>
          <label className="grid gap-1.5 font-medium">Bạn viết<Textarea required maxLength={1000} placeholder={learner ? "Cách dạy có hợp không, điều bạn muốn khác đi" : "Học sinh đang ở mức nào, nên học gì trước"} value={text} onChange={(e) => setText(e.target.value)} /></label>
          <ErrorBox error={error} />
          <Button type="submit" size="sm" variant="outline" className="w-fit" disabled={pending || !text.trim() || text.trim() === mine}>{pending ? "Đang gửi…" : mine ? "Lưu bản sửa" : "Gửi phản hồi"}</Button>
          <p className="text-muted-foreground">Chỉ bạn và {learner ? "gia sư" : "học sinh"} đọc được. Không hiện trên hồ sơ, không tính vào đánh giá.</p>
        </form>
      </CardContent>
    </Card>
  );
}
