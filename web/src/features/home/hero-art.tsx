import { BadgeCheck, Calculator, CalendarCheck, FlaskConical, Languages } from "lucide-react";

/** Decorative hero picture: a drawn student on a navy blob with floating UI cards. No statistics in it. */
export function HeroArt() {
  return (
    <div aria-hidden="true" className="relative mx-auto h-[420px] w-full max-w-[480px] select-none">
      <svg viewBox="0 0 480 420" className="absolute inset-0 size-full">
        <path fill="var(--navy)" d="M262 34c74 6 150 52 164 128s-30 170-108 206-176 26-228-38S36 176 78 112 188 28 262 34Z" />
        <circle cx="70" cy="70" r="5" fill="var(--highlight)" />
        <circle cx="430" cy="360" r="38" fill="none" stroke="var(--highlight)" strokeWidth="2" strokeDasharray="4 6" />
        {/* student */}
        <path fill="#334155" d="M196 392c0-30 8-52 24-62h80c16 10 24 32 24 62Z" />
        <path fill="var(--primary)" d="M180 300c0-46 34-74 80-74s80 28 80 74v38c0 8-6 14-14 14H194c-8 0-14-6-14-14Z" />
        <rect x="236" y="208" width="48" height="30" rx="10" fill="#F2C6A0" />
        <circle cx="260" cy="168" r="50" fill="#F8D7B4" />
        <path fill="#3F2A1D" d="M210 160c0-34 22-56 52-56 28 0 50 20 50 52-14-14-34-20-56-18-18 2-32 10-46 22Z" />
        <circle cx="242" cy="172" r="4" fill="#3F2A1D" />
        <circle cx="278" cy="172" r="4" fill="#3F2A1D" />
        <path d="M246 192c8 7 20 7 28 0" fill="none" stroke="#3F2A1D" strokeWidth="3" strokeLinecap="round" />
        <rect x="214" y="262" width="92" height="66" rx="6" fill="var(--pastel-4)" transform="rotate(-8 260 295)" />
        <rect x="222" y="272" width="44" height="6" rx="3" fill="var(--navy)" opacity=".5" transform="rotate(-8 260 295)" />
        <path fill="var(--highlight)" d="m396 104 6 14 14 6-14 6-6 14-6-14-14-6 14-6Z" />
      </svg>
      <span className="absolute top-24 right-0 flex items-center gap-2 rounded-xl bg-success px-3 py-2 text-sm font-semibold text-white shadow-lg">
        <BadgeCheck className="size-5" /> Hồ sơ đã duyệt
      </span>
      <span className="absolute bottom-6 left-2 flex items-center gap-3 rounded-xl bg-white px-3 py-2 shadow-lg">
        <span className="flex size-9 items-center justify-center rounded-full bg-highlight text-heading"><CalendarCheck className="size-5" /></span>
        <span className="grid text-xs text-muted-foreground"><span className="text-sm font-semibold text-heading">Đặt lịch thành công</span>Buổi học thứ 3, 19:00</span>
      </span>
      {[
        { Icon: Calculator, cls: "top-16 left-6" },
        { Icon: Languages, cls: "top-2 right-24" },
        { Icon: FlaskConical, cls: "right-6 bottom-36" },
      ].map(({ Icon, cls }) => (
        <span key={cls} className={`absolute flex size-11 items-center justify-center rounded-xl bg-white text-primary shadow-md ${cls}`}><Icon className="size-5" /></span>
      ))}
    </div>
  );
}
