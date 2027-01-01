"use client";
import Link from "next/link";
import { Avatar } from "@/components/avatar";
import { Empty, ErrorBox, PageTitle, StatusBadge } from "@/components/common";
import { Badge } from "@/components/ui/badge";
import { buttonVariants } from "@/components/ui/button";
import { UrlTabs } from "@/components/url-tabs";
import { MODE_LABEL, planLabel } from "@/config/labels";
import { placeArea } from "@/features/places/place";
import { useCatalog } from "@/features/tutors/catalog";
import { useNow } from "@/hooks/use-now";
import { fmtDate, fmtDateTime } from "@/lib/api";
import { isoToday } from "@/lib/week";
import type { PlanCard } from "@/types/api";
import { TrialList } from "@/features/trials/trial-list";
import { avatarSrc } from "./course-card";
import { guardianOf, isHeld, personOf, requestsOf, turnText, weekText } from "./courses";
import { CardsSkeleton } from "./courses-view";
import type { Role } from "./plan/session-state";
import { mayUrge } from "./last-payment";
import { useMyPlans } from "./use-my-plans";

/** /learner/requests, /tutor/requests: what is not paid for yet, and what came to nothing. */
export function RequestsView({ role }: { role: Role }) {
  const { data, error, reload } = useMyPlans(role);
  const now = useNow();
  const tutor = role === "TUTOR";
  const requests = data && requestsOf(data);
  const list = (title: string, plans: PlanCard[], empty: React.ReactNode) =>
    plans.length ? <><h2 className="sr-only">{title}</h2><ul className="grid grid-cols-[minmax(0,1fr)] gap-4 lg:grid-cols-2">{plans.map((p) => <RequestCard key={p.id} plan={p} role={role} now={now} />)}</ul></> : <Empty>{empty}</Empty>;
  return (
    <>
      <PageTitle title={tutor ? "Yêu cầu học" : "Yêu cầu đã gửi"} description={tutor ? "Học sinh muốn học với bạn. Lịch chỉ được giữ khi bạn nhận yêu cầu." : "Theo dõi phản hồi của gia sư và thanh toán để chốt lịch."}>
        {!tutor && <Link href="/tutors" className={buttonVariants({ variant: "outline" })}>Tìm gia sư</Link>}
      </PageTitle>
      {error && <div className="mb-4"><ErrorBox error={error} onRetry={() => void reload()} /></div>}
      {!requests ? !error && <CardsSkeleton label="Đang tải yêu cầu…" /> : (
        <UrlTabs label="Nhóm yêu cầu" tabs={[
          { id: "dang-cho", title: `Đang chờ (${requests.waiting.length})`, content: list("Đang chờ", requests.waiting, tutor
            ? <>Không có yêu cầu nào đang chờ. Hồ sơ đã duyệt và <Link href="/tutor/availability" className="font-medium text-primary hover:underline">lịch rảnh</Link> giúp học sinh tìm thấy bạn.</>
            : <>Không có yêu cầu nào đang chờ. <Link href="/tutors" className="font-medium text-primary hover:underline">Tìm gia sư</Link> để gửi yêu cầu học.</>) },
          { id: "lich-su", title: `Lịch sử (${requests.history.length})`, content: list("Lịch sử", requests.history, "Chưa có yêu cầu nào bị từ chối, hủy hoặc hết hạn.") },
          { id: "hoc-thu", title: "Học thử", content: <><h2 className="sr-only">Học thử</h2><TrialList role={role} /></> },
        ]} />
      )}
    </>
  );
}

function RequestCard({ plan: p, role, now }: { plan: PlanCard; role: Role; now: number }) {
  const { subjectLevel } = useCatalog();
  const tutor = role === "TUTOR";
  const person = personOf(p.partner, role);
  const guardian = guardianOf(p.partner);
  const wants = [p.sessionsPerWeek && `${p.sessionsPerWeek} buổi/tuần`, p.weeks && `${p.weeks} tuần`, p.startDate && `từ ${fmtDate(p.startDate)}`].filter(Boolean).join(", ");
  const late = p.status === "REQUESTED" && p.startDate !== null && p.startDate < isoToday();
  const held = p.status === "PROPOSED" && isHeld(p, now);
  const [href, label] = held && !tutor ? [`/learner/plans/${p.id}/payment`, mayUrge(p) ? "Thanh toán" : "Xem thanh toán"] : [`${tutor ? "/tutor" : "/learner"}/plans/${p.id}`, tutor && p.status === "REQUESTED" ? "Trả lời yêu cầu" : "Xem chi tiết"];
  const act = label !== "Xem chi tiết";
  const turn = turnText(p, role, now);
  return (
    <li className="grid grid-cols-[minmax(0,1fr)] content-start gap-3 rounded-xl border bg-white p-4">
      <div className="flex items-start gap-3">
        <Avatar name={p.partner.learner?.studentName ?? p.partner.name} src={avatarSrc(p)} />
        <div className="min-w-0 flex-1">
          <div className="flex flex-wrap items-start justify-between gap-x-3 gap-y-1">
            <h3 className="min-w-0 font-semibold text-heading wrap-anywhere">{tutor ? person : subjectLevel(p)}</h3>
            <span className="flex flex-wrap gap-1.5">{p.renewedFrom && <Badge variant="secondary">Gia hạn</Badge>}<StatusBadge value={planLabel(p, role, now)} /></span>
          </div>
          <p className="text-sm text-muted-foreground wrap-anywhere">{[tutor ? subjectLevel(p) : person, MODE_LABEL[p.mode]].join(" · ")}</p>
          {tutor && guardian && <p className="text-sm text-muted-foreground wrap-anywhere">Phụ huynh: {guardian}</p>}
        </div>
      </div>
      <div className="grid gap-1 text-sm">
        {wants && <p>{wants}</p>}
        {p.weekly.length > 0 && <p>{p.status === "REQUESTED" ? "Muốn học" : "Lịch"}: <span className="tabular-nums">{weekText(p.weekly)}</span></p>}
        {p.place && <p>Học tại: {placeArea(p.place)}</p>}
        {p.note && <p className="line-clamp-3 text-muted-foreground wrap-anywhere">“{p.note}”</p>}
        {turn && <p className={act ? "font-medium text-warning" : "font-medium text-heading"}>{turn}</p>}
        {late && <p className="font-medium text-warning">Ngày bắt đầu mong muốn đã qua.{!tutor && " Bạn có thể hủy và gửi yêu cầu mới."}</p>}
        {p.rejectReason && <p className="wrap-anywhere">Lý do: {p.rejectReason}</p>}
      </div>
      <div className="mt-auto flex flex-wrap items-center justify-between gap-3">
        <span className="text-xs text-muted-foreground">Gửi {fmtDateTime(p.createdAt)}</span>
        <Link href={href} className={buttonVariants({ variant: act ? "default" : "outline" })} aria-label={`${label}: ${tutor ? person : subjectLevel(p)}`}>{label}</Link>
      </div>
    </li>
  );
}
