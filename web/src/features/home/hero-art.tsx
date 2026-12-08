import { BadgeCheck, Calculator, CalendarCheck, FlaskConical, Languages } from "lucide-react";

/** Decorative hero picture: a drawn student centred in a navy circle with floating UI cards. No statistics in it. */
export function HeroArt() {
  return (
    <div aria-hidden="true" className="relative mx-auto h-[420px] w-full max-w-[480px] select-none">
      <svg viewBox="0 0 480 420" className="absolute inset-0 size-full">
        <defs>
          <clipPath id="hero-circle"><circle cx="240" cy="210" r="180" /></clipPath>
        </defs>
        <circle cx="240" cy="210" r="180" fill="var(--navy)" />
        <circle cx="70" cy="64" r="6" fill="var(--highlight)" />
        <circle cx="432" cy="372" r="30" fill="none" stroke="var(--highlight)" strokeWidth="2" strokeDasharray="4 6" />
        <path fill="var(--highlight)" d="m410 70 6 14 14 6-14 6-6 14-6-14-14-6 14-6Z" />
        {/* student, centred on x = 240 and clipped to the circle so nothing sticks out */}
        <g clipPath="url(#hero-circle)">
          <rect x="176" y="330" width="128" height="80" rx="8" fill="#334155" />
          <path fill="var(--primary)" d="M160 300c0-46 34-74 80-74s80 28 80 74v38c0 8-6 14-14 14H174c-8 0-14-6-14-14Z" />
          <rect x="216" y="208" width="48" height="30" rx="10" fill="#F2C6A0" />
          <circle cx="240" cy="168" r="50" fill="#F8D7B4" />
          <path fill="#3F2A1D" d="M190 160c0-34 22-56 52-56 28 0 50 20 50 52-14-14-34-20-56-18-18 2-32 10-46 22Z" />
          <circle cx="222" cy="172" r="4" fill="#3F2A1D" />
          <circle cx="258" cy="172" r="4" fill="#3F2A1D" />
          <path d="M226 192c8 7 20 7 28 0" fill="none" stroke="#3F2A1D" strokeWidth="3" strokeLinecap="round" />
          <rect x="194" y="262" width="92" height="66" rx="6" fill="var(--pastel-4)" transform="rotate(-6 240 295)" />
          <rect x="202" y="272" width="44" height="6" rx="3" fill="var(--navy)" opacity=".5" transform="rotate(-6 240 295)" />
        </g>
      </svg>
      <span className="absolute top-28 right-0 flex items-center gap-2 rounded-xl bg-success px-3 py-2 text-sm font-semibold text-white shadow-lg">
        <BadgeCheck className="size-5" /> Hồ sơ đã duyệt
      </span>
      <span className="absolute bottom-6 left-0 flex items-center gap-3 rounded-xl bg-white px-3 py-2 shadow-lg">
        <span className="flex size-9 items-center justify-center rounded-full bg-highlight text-heading"><CalendarCheck className="size-5" /></span>
        <span className="grid text-xs text-muted-foreground"><span className="text-sm font-semibold text-heading">Đặt lịch thành công</span>Buổi học thứ 3, 19:00</span>
      </span>
      {[
        { Icon: Calculator, cls: "top-14 left-6" },
        { Icon: Languages, cls: "top-0 right-24" },
        { Icon: FlaskConical, cls: "right-4 bottom-28" },
      ].map(({ Icon, cls }) => (
        <span key={cls} className={`absolute flex size-11 items-center justify-center rounded-xl bg-white text-primary shadow-md ${cls}`}><Icon className="size-5" /></span>
      ))}
    </div>
  );
}
