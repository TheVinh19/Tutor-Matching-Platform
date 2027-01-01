"use client";
import { useEffect, useEffectEvent } from "react";
import Link from "next/link";
import { useSearchParams } from "next/navigation";
import { Empty, ErrorBox, NativeSelect, PageTitle, Skeleton } from "@/components/common";
import { buttonVariants } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { UrlTabs } from "@/components/url-tabs";
import { MODE_LABEL } from "@/config/labels";
import { useKnownMe } from "@/features/identity/use-me";
import { useCatalog } from "@/features/tutors/catalog";
import { useKeptText } from "@/hooks/use-kept-text";
import { useNow } from "@/hooks/use-now";
import { useUrlState } from "@/hooks/use-url-state";
import { CourseCard } from "./course-card";
import { coursesOf, matches, type CourseGroup } from "./courses";
import type { Role } from "./plan/session-state";
import { useMyPlans } from "./use-my-plans";

const TABS: { id: CourseGroup; title: Record<Role, string>; empty: Record<Role, string> }[] = [
  { id: "dang-hoc", title: { LEARNER: "Đang học", TUTOR: "Đang dạy" }, empty: { LEARNER: "Bạn chưa có khóa học nào đang học.", TUTOR: "Bạn chưa có lớp nào đang dạy." } },
  { id: "sap-bat-dau", title: { LEARNER: "Sắp bắt đầu", TUTOR: "Sắp bắt đầu" }, empty: { LEARNER: "Không có khóa học nào sắp bắt đầu.", TUTOR: "Không có lớp nào sắp bắt đầu." } },
  { id: "da-ket-thuc", title: { LEARNER: "Đã kết thúc", TUTOR: "Đã kết thúc" }, empty: { LEARNER: "Chưa có khóa học nào kết thúc.", TUTOR: "Chưa có lớp nào kết thúc." } },
];

/** /learner/courses, /tutor/courses: what is paid for, one card per course. Requests are on their own page. */
export function CoursesView({ role }: { role: Role }) {
  const { data, error, reload } = useMyPlans(role);
  const { subject, subjectLevel } = useCatalog();
  const now = useNow();
  const tutor = role === "TUTOR";
  const courses = data ? coursesOf(data, now) : null;
  const subjects = [...new Set(courses?.map((c) => c.current.subjectCode))];
  const [text, setText] = useKeptText("courses");
  const [subjectCode, setSubjectCode] = useUrlState<string>("mon", "", (v) => !courses || subjects.includes(v));
  const [mode, setMode] = useUrlState<string>("hinh-thuc", "", (v) => v === "ONLINE" || v === "OFFLINE");
  // One course shows no search row, so a filter that was kept must not hide it.
  const filter = courses && courses.length > 1 ? { text, subject: subjectCode, mode } : { text: "", subject: "", mode: "" };
  // The way back from a course opens the list as it was left.
  const where = useSearchParams().toString();
  const [, keepList] = useKeptText("courses-list");
  const me = useKnownMe();
  const remember = useEffectEvent(() => keepList(where && `?${where}`));
  useEffect(() => { if (me) remember(); }, [where, me]);
  const clear = () => { setText(""); setSubjectCode(""); setMode(""); };
  const shown = courses?.filter((c) => matches(c, filter, subjectLevel)) ?? [];
  const filtered = filter.text.trim() !== "" || filter.subject !== "" || filter.mode !== "";
  const base = tutor ? "/tutor" : "/learner";
  return (
    <>
      <PageTitle title={tutor ? "Lớp học của tôi" : "Khóa học của tôi"} description={tutor ? "Các lớp đã chốt lịch. Các kỳ gia hạn nằm chung một thẻ." : "Các khóa đã chốt lịch. Các kỳ gia hạn nằm chung một thẻ."}>
        {!tutor && <Link href="/tutors" className={buttonVariants({ variant: "outline" })}>Tìm gia sư</Link>}
      </PageTitle>
      {error && <div className="mb-4"><ErrorBox error={error} onRetry={() => void reload()} /></div>}
      {!courses ? !error && <CardsSkeleton label="Đang tải khóa học…" /> : courses.length === 0 ? (
        <Empty>
          {tutor ? "Bạn chưa có lớp nào. Khi học sinh thanh toán một kế hoạch, lớp học hiện ở đây. " : "Bạn chưa có khóa học nào. Khóa học hiện ở đây sau khi bạn thanh toán để chốt lịch. "}
          <Link href={`${base}/requests`} className="font-medium text-primary hover:underline">{tutor ? "Xem yêu cầu học" : "Xem yêu cầu đã gửi"}</Link>
        </Empty>
      ) : (
        <div className="grid gap-4">
          {courses.length > 1 && (
            <div role="search" className="grid grid-cols-2 gap-2 sm:grid-cols-[1fr_auto_auto]">
              <Input type="search" aria-label="Tìm khóa học" placeholder={tutor ? "Tìm theo tên học sinh hoặc môn" : "Tìm theo tên gia sư hoặc môn"} className="bg-white max-sm:col-span-2" value={filter.text} onChange={(e) => setText(e.target.value)} />
              <NativeSelect aria-label="Môn" className="bg-white" value={filter.subject} onChange={(e) => setSubjectCode(e.target.value)}>
                <option value="">Mọi môn</option>{subjects.map((code) => <option key={code} value={code}>{subject(code)}</option>)}
              </NativeSelect>
              <NativeSelect aria-label="Hình thức" className="bg-white" value={filter.mode} onChange={(e) => setMode(e.target.value)}>
                <option value="">Mọi hình thức</option><option value="ONLINE">{MODE_LABEL.ONLINE}</option><option value="OFFLINE">{MODE_LABEL.OFFLINE}</option>
              </NativeSelect>
            </div>
          )}
          <UrlTabs label={tutor ? "Nhóm lớp học" : "Nhóm khóa học"} tabs={TABS.map(({ id, title, empty }) => {
            const own = shown.filter((c) => c.group === id);
            return {
              id, title: `${title[role]} (${own.length})`,
              content: own.length ? <><h2 className="sr-only">{title[role]}</h2><ul className="grid gap-4 lg:grid-cols-2">{own.map((c) => <CourseCard key={c.id} course={c} role={role} now={now} />)}</ul></>
                : <Empty>{filtered ? <>Không có kết quả khớp bộ lọc. <button type="button" className="font-medium text-primary hover:underline" onClick={clear}>Xóa bộ lọc</button></> : empty[role]}</Empty>,
            };
          })} />
        </div>
      )}
    </>
  );
}

export function CardsSkeleton({ label }: { label: string }) {
  return <div role="status" className="grid gap-4 lg:grid-cols-2"><span className="sr-only">{label}</span><Skeleton className="h-56" /><Skeleton className="h-56" /></div>;
}
