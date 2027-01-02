"use client";
import Link from "next/link";
import { useState } from "react";
import { Star } from "lucide-react";
import { Empty, ErrorBox, Loading, NativeSelect, PageTitle } from "@/components/common";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { coursesOf } from "@/features/booking/courses";
import { useMyPlans } from "@/features/booking/use-my-plans";
import { useCatalog } from "@/features/tutors/catalog";
import { useLoad } from "@/hooks/use-load";
import { useNow } from "@/hooks/use-now";
import { useOnReturn } from "@/hooks/use-on-return";
import { useUrlState } from "@/hooks/use-url-state";
import { fmtClock, fmtDate } from "@/lib/api";
import { plain } from "@/lib/plain";
import { dayText } from "@/lib/week";
import type { PlanPage, Share } from "@/types/api";
import { MaterialList } from "./material-list";

const isUuid = (v: string) => /^[0-9a-f-]{36}$/.test(v);

/** /learner/materials: everything every tutor has given to this learner. */
export function MyMaterials() {
  const shares = useLoad<Share[]>("/v1/coursework/materials");
  const plans = useMyPlans("LEARNER");
  const { subject, subjectLevel } = useCatalog();
  const now = useNow();
  useOnReturn(() => void shares.reload());
  const [tutor, setTutor] = useUrlState<string>("gia-su", "", isUuid);
  const [code, setCode] = useUrlState<string>("mon", "", (v) => /^[A-Z0-9_]+$/.test(v));
  const [course, setCourse] = useUrlState<string>("lop", "", isUuid);
  const [period, setPeriod] = useUrlState<string>("ky", "", isUuid);
  const [lesson, setLesson] = useUrlState<string>("buoi", "", isUuid);
  const [star, setStar] = useUrlState<string>("dau-sao", "", (v) => v === "1");
  const [text, setText] = useState("");
  const all = coursesOf(plans.data ?? [], now).filter((c) => shares.data?.some((s) => s.courseId === c.id));
  const at = all.find((c) => c.id === course);
  const page = useLoad<PlanPage>(at && period ? `/v1/bookings/plans/${period}` : null);

  if (shares.error ?? plans.error) return <><PageTitle title="Tài liệu" /><ErrorBox error={shares.error ?? plans.error} onRetry={() => { void shares.reload(); void plans.reload(); }} /></>;
  if (!shares.data || !plans.data) return <><PageTitle title="Tài liệu" /><Loading className="h-64" /></>;
  const courseOf = (s: Share) => all.find((c) => c.id === s.courseId);
  const words = plain(text).split(/\s+/);
  const shown = shares.data.filter((s) => {
    const c = courseOf(s);
    return (!tutor || c?.current.tutorId === tutor) && (!code || c?.current.subjectCode === code) && (!course || s.courseId === course) && (!period || s.planId === period || s.scope === "COURSE") && (!lesson || s.sessionId === lesson)
      && (!star || s.view.starred) && words.every((w) => plain(`${s.title} ${s.description} ${s.source}`).includes(w));
  });
  const tutors = [...new Map(all.map((c) => [c.current.tutorId, c.current.partner.name ?? "Gia sư"]))];
  const filtered = !!(tutor || code || course || period || lesson || star || text);
  const clear = () => { setTutor(""); setCode(""); setCourse(""); setPeriod(""); setLesson(""); setStar(""); setText(""); };
  const groups = [...Map.groupBy(shown, (s) => s.courseId)];
  return (
    <>
      <PageTitle title="Tài liệu" description="Tài liệu gia sư đã mở cho bạn ở mọi khóa học." />
      {!shares.data.length ? <Empty>Chưa có tài liệu nào. Khi gia sư chia sẻ, bạn sẽ nhận được thông báo.</Empty> : (
        <div className="grid grid-cols-[minmax(0,1fr)] gap-4">
          <div className="grid gap-2 sm:grid-cols-2 lg:grid-cols-3">
            <Input type="search" aria-label="Tìm tài liệu" placeholder="Tìm theo tên" maxLength={100} value={text} onChange={(e) => setText(e.target.value)} />
            <NativeSelect aria-label="Gia sư" value={tutor} onChange={(e) => setTutor(e.target.value)}><option value="">Mọi gia sư</option>{tutors.map(([id, name]) => <option key={id} value={id}>{name}</option>)}</NativeSelect>
            <NativeSelect aria-label="Môn" value={code} onChange={(e) => setCode(e.target.value)}><option value="">Mọi môn</option>{[...new Set(all.map((c) => c.current.subjectCode))].map((s) => <option key={s} value={s}>{subject(s)}</option>)}</NativeSelect>
            <NativeSelect aria-label="Khóa học" value={course} onChange={(e) => { setCourse(e.target.value); setPeriod(""); setLesson(""); }}><option value="">Mọi khóa học</option>{all.map((c) => <option key={c.id} value={c.id}>{subjectLevel(c.current)} · {c.current.partner.name ?? "Gia sư"}</option>)}</NativeSelect>
            {at && <NativeSelect aria-label="Kỳ" value={period} onChange={(e) => { setPeriod(e.target.value); setLesson(""); }}><option value="">Mọi kỳ</option>{at.periods.map((p, i) => <option key={p.id} value={p.id}>Kỳ {i + 1} ({fmtDate(p.startDate)})</option>)}</NativeSelect>}
            {at && period && <NativeSelect aria-label="Buổi" value={lesson} onChange={(e) => setLesson(e.target.value)}><option value="">Mọi buổi</option>{page.data?.sessions.filter((x) => shares.data!.some((s) => s.sessionId === x.id)).map((x) => <option key={x.id} value={x.id}>{dayText(x.startAt)}, {fmtClock(x.startAt)}</option>)}</NativeSelect>}
            <Button variant={star ? "default" : "outline"} className="w-fit" aria-pressed={!!star} onClick={() => setStar(star ? "" : "1")}><Star aria-hidden /> Có dấu sao</Button>
          </div>
          <p className="flex flex-wrap items-center gap-2 text-sm text-muted-foreground" aria-live="polite">{shown.length} tài liệu{filtered && <Button size="sm" variant="ghost" onClick={clear}>Xóa bộ lọc</Button>}</p>
          {groups.map(([id, list]) => {
            const c = courseOf(list[0]);
            return (
              <section key={id} className="grid grid-cols-[minmax(0,1fr)] gap-2">
                <h2 className="font-semibold text-heading">{c ? <Link href={`/learner/plans/${c.current.id}?tab=tai-lieu`} className="hover:underline">{subjectLevel(c.current)} · {c.current.partner.name ?? "Gia sư"}</Link> : "Khóa học khác"}</h2>
                <MaterialList shares={list} role="LEARNER" onChange={shares.reload} about={(s) => `mở ${fmtDate(s.releasedAt)}`} />
              </section>
            );
          })}
          {!shown.length && <Empty>Không có tài liệu nào khớp.</Empty>}
        </div>
      )}
    </>
  );
}
