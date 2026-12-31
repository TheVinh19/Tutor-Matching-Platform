import { useState } from "react";
import { ErrorBox, Skeleton } from "@/components/common";
import { Button } from "@/components/ui/button";
import { MODE_LABEL } from "@/config/labels";
import { placeName } from "@/features/places/place";
import { EditForRequest, studentLine } from "@/features/identity/learner-edit";
import { reloadMe } from "@/features/identity/use-me";
import { useLoad } from "@/hooks/use-load";
import { useOnReturn } from "@/hooks/use-on-return";
import { fmtDate } from "@/lib/api";
import { sameBlock, SESSION } from "@/lib/week";
import type { LearnerInfo, Me, PublicTutor } from "@/types/api";
import { FeeEstimate, type Tuition } from "./fee";
import { byDay, endOf, slotText, type Draft, type RequestFlow } from "./request-flow";
import type { Names } from "./step-subject";

const Row = ({ label, children }: { label: string; children: React.ReactNode }) => (
  <div className="grid grid-cols-[8.5rem_1fr] gap-3"><dt className="text-muted-foreground">{label}</dt><dd className="min-w-0 font-medium">{children}</dd></div>
);

function Group({ title, onEdit, note, children }: { title: string; onEdit?: () => void; note?: React.ReactNode; children?: React.ReactNode }) {
  return (
    <section aria-label={title} className="border-b pb-4">
      <div className="mb-2 flex items-center justify-between gap-3">
        <h3 className="font-semibold text-heading">{title}</h3>
        {onEdit && <Button variant="link" className="-mr-3" aria-label={`Chỉnh sửa ${title.toLowerCase()}`} onClick={onEdit}>Chỉnh sửa</Button>}
      </div>
      {children && <dl className="grid gap-1.5 text-sm">{children}</dl>}
      {note}
    </section>
  );
}

/**
 * The part of the profile that goes with the request; booking-service copies it when the request is sent. Read when the last step opens and when
 * the tab comes back, as it can be edited in another one. ready: shown as it is now, or not to be had, which must not stop a request.
 */
export function useTutorSees(open: boolean) {
  const me = useLoad<Me>(open ? "/v1/identity/me" : null);
  const info = useLoad<LearnerInfo>(open ? "/v1/identity/me/learner-profile" : null);
  const failed = me.error ?? info.error;
  const reload = async () => { await Promise.all([me.reload(), info.reload()]); };
  useOnReturn(() => { if (open) void reload(); });
  return { me: me.data, info: info.data, failed, reload, ready: !me.loading && !info.loading && (failed !== null || (me.data !== null && info.data !== null)) };
}

function TutorSees({ me, info, failed, reload }: ReturnType<typeof useTutorSees>) {
  const [editing, setEditing] = useState(false);
  const missing = <span className="font-normal text-muted-foreground">Chưa có</span>;
  const title = "Gia sư sẽ thấy về bạn";
  if (!me || !info || (failed && !editing)) { // never closes a form somebody is typing in
    return (
      <Group title={title} note={failed ? (
        <div className="grid gap-2">
          <ErrorBox error={failed} onRetry={() => void reload()} />
          <p className="text-sm text-muted-foreground">Bạn vẫn gửi được yêu cầu. Gia sư sẽ thấy họ tên, người học, lớp, mục tiêu và khu vực trong hồ sơ của bạn.</p>
        </div>
      ) : <Skeleton className="h-20" />} />
    );
  }
  return (
    <>
      <Group title={title} onEdit={() => setEditing(true)}
        note={<p className="mt-2 text-sm text-muted-foreground">Ảnh đại diện hiện tại và số điện thoại chỉ hiện với gia sư sau khi bạn thanh toán, chốt lịch. Đổi ảnh sau khi gửi thì gia sư không thấy ảnh mới.</p>}>
        <Row label="Người đứng tên">{me.fullName ?? missing}</Row>
        <Row label="Người học">{studentLine(me, info) || missing}</Row>
        <Row label="Mục tiêu">{info.goal ? <span className="wrap-anywhere whitespace-pre-line">{info.goal}</span> : missing}</Row>
        <Row label="Khu vực">{info.area ?? missing}</Row>
      </Group>
      <EditForRequest me={me} info={info} open={editing} onClose={() => setEditing(false)} onSaved={() => Promise.all([reload(), reloadMe()])} />
    </>
  );
}

export function StepReview({ tutor, names, tuition, draft, sending, flow, sees }: { tutor: PublicTutor; names: Names; tuition: Tuition; draft: Draft; sending: boolean; flow: RequestFlow; sees: ReturnType<typeof useTutorSees> }) {
  const old = flow.renew?.plan;
  const before = flow.renew?.slots ?? [];
  const same = before.length === draft.picked.length && before.every((b) => draft.picked.some((p) => sameBlock(p, b)));
  const at = <Row label="Địa điểm học">{draft.place && placeName(draft.place)}{draft.place?.detail && <span className="block font-normal text-muted-foreground">{draft.place.detail}</span>}</Row>;
  return (
    <fieldset disabled={sending} className="grid min-w-0 gap-4">
      <Group title="Môn học" onEdit={old ? undefined : () => flow.go(1)}>
        <Row label="Gia sư">{tutor.fullName}, Hạng {tutor.rank}</Row>
        <Row label="Môn và cấp học">{draft.subject && `${names.subject(draft.subject.subjectCode)} · ${names.level(draft.subject.levelCode)}`}</Row>
        <Row label="Hình thức">{draft.mode && MODE_LABEL[draft.mode]}</Row>
        {draft.mode === "OFFLINE" && !old && at}
      </Group>
      <Group title={old ? "Kỳ học mới" : "Kế hoạch học"} onEdit={() => flow.go(2)}>
        {old?.startDate && old.endDate && <Row label="Kỳ hiện tại">{fmtDate(old.startDate)} đến {fmtDate(old.endDate)}</Row>}
        <Row label={old ? "Kỳ mới" : "Thời gian"}>{fmtDate(draft.startDate)} đến {fmtDate(endOf(draft))} ({draft.weeks} tuần)</Row>
        {draft.mode === "OFFLINE" && old && at}
        <Row label="Số buổi">{draft.perWeek} buổi mỗi tuần, dự kiến {draft.perWeek * draft.weeks} buổi</Row>
        <Row label="Mỗi buổi">{SESSION / 60} tiếng</Row>
      </Group>
      <Group title="Lịch học hằng tuần" onEdit={() => flow.go(3)}>
        {before.length > 0 && (same ? <Row label="So với kỳ trước">Giữ nguyên giờ học</Row>
          : <Row label="Kỳ trước"><ul className="grid gap-1 font-normal text-muted-foreground tabular-nums">{byDay(before).map((b) => <li key={b.dayOfWeek}>{slotText(b)}</li>)}</ul></Row>)}
        <Row label={before.length > 0 && !same ? "Kỳ mới" : "Các buổi"}>
          <ul className="grid gap-1 tabular-nums">{byDay(draft.picked).map((b) => <li key={b.dayOfWeek}>{slotText(b)}</li>)}</ul>
        </Row>
      </Group>
      <TutorSees {...sees} />
      <div className="rounded-xl bg-muted p-4 text-sm">
        <FeeEstimate tuition={tuition} draft={draft} />
        <p className="mt-3">Bạn chưa cần thanh toán ngay. Học phí chính thức được xác định khi gia sư nhận yêu cầu.</p>
      </div>
      <section aria-label="Sau khi gửi" className="text-sm">
        <h3 className="font-semibold text-heading">Sau khi gửi</h3>
        <ol className="mt-1 grid list-decimal gap-1 pl-5">
          <li>Gia sư nhận hoặc từ chối đúng các buổi bạn chọn.</li>
          <li>Khi gia sư nhận, lịch được giữ cho bạn tối đa 24 giờ.</li>
          <li>Bạn thanh toán trong thời gian đó để chốt lịch.</li>
        </ol>
      </section>
    </fieldset>
  );
}
