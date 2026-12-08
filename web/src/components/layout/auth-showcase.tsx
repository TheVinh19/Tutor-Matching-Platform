import { BadgeCheck, CalendarDays, Trophy } from "lucide-react";

const POINTS = [
  { Icon: BadgeCheck, text: "Gia sư được duyệt hồ sơ, môn và cấp học" },
  { Icon: CalendarDays, text: "Kế hoạch học rõ ràng, ca 120 phút, tự kiểm tra trùng lịch" },
  { Icon: Trophy, text: "Bài kiểm tra và bảng điểm theo dõi tiến bộ" },
];

/** Left panel of the sign-in pages; no heading so the form keeps the page's only h1. */
export function AuthShowcase() {
  return (
    <div className="relative overflow-hidden rounded-2xl bg-navy p-10 text-white">
      <span aria-hidden className="absolute -top-20 -right-16 size-64 rounded-full bg-white/5" />
      <span aria-hidden className="absolute -bottom-24 -left-10 size-56 rounded-full bg-white/5" />
      <p className="relative text-xs font-semibold tracking-widest text-highlight">LUMI</p>
      <p className="relative mt-3 text-3xl leading-tight font-extrabold">Học đúng gia sư, tiến bộ rõ ràng</p>
      <ul className="relative mt-8 grid gap-4">
        {POINTS.map(({ Icon, text }) => (
          <li key={text} className="flex items-start gap-3">
            <span className="flex size-10 shrink-0 items-center justify-center rounded-xl bg-white/10 text-highlight"><Icon className="size-5" aria-hidden /></span>
            <span className="pt-2 text-white/85">{text}</span>
          </li>
        ))}
      </ul>
    </div>
  );
}
