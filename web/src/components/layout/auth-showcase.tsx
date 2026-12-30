"use client";
import { usePathname, useSearchParams } from "next/navigation";
import { BadgeCheck, CalendarDays, Inbox, Trophy } from "lucide-react";

const LEARNER = [
  { Icon: BadgeCheck, text: "Gia sư được duyệt hồ sơ, môn và cấp học" },
  { Icon: CalendarDays, text: "Kế hoạch học rõ ràng, ca 120 phút, tự kiểm tra trùng lịch" },
  { Icon: Trophy, text: "Bài kiểm tra và bảng điểm theo dõi tiến bộ" },
];
const TUTOR = [
  { Icon: CalendarDays, text: "Tự khai lịch nhận dạy trong tuần" },
  { Icon: Inbox, text: "Nhận yêu cầu học, tự quyết định nhận hay từ chối" },
  { Icon: Trophy, text: "Theo dõi học sinh bằng bài kiểm tra và bảng điểm" },
];

/** Left panel of the sign-in pages; no heading so the form keeps the page's only h1. */
export function AuthShowcase() {
  const params = useSearchParams();
  const tutor = usePathname() === "/register" && params.get("role") === "TUTOR";
  return (
    <div className="relative overflow-hidden rounded-2xl bg-navy p-10 text-white">
      <span aria-hidden className="absolute -top-20 -right-16 size-64 rounded-full bg-white/5" />
      <span aria-hidden className="absolute -bottom-24 -left-10 size-56 rounded-full bg-white/5" />
      <p className="relative text-xs font-semibold tracking-widest text-highlight">LUMI</p>
      <p className="relative mt-3 text-3xl leading-tight font-extrabold">{tutor ? "Dạy theo lịch của bạn, tiến bộ rõ ràng" : "Học đúng gia sư, tiến bộ rõ ràng"}</p>
      <ul className="relative mt-8 grid gap-4">
        {(tutor ? TUTOR : LEARNER).map(({ Icon, text }) => (
          <li key={text} className="flex items-start gap-3">
            <span className="flex size-10 shrink-0 items-center justify-center rounded-xl bg-white/10 text-highlight"><Icon className="size-5" aria-hidden /></span>
            <span className="pt-2 text-white/85">{text}</span>
          </li>
        ))}
      </ul>
    </div>
  );
}
