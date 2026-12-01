import { BadgeCheck, CalendarCheck, MapPin, Monitor } from "lucide-react";

const DAYS = ["T2", "T3", "T4", "T5", "T6", "T7", "CN"];
/** Free cells of the sample week: [day index, row] with rows 0 = sáng, 1 = chiều, 2 = tối. */
const FREE = new Set(["0-2", "1-2", "2-0", "3-2", "5-0", "5-1", "6-1"]);

/**
 * Hero picture: what a parent sees when searching — a sample tutor profile with subjects, free time and the approved mark.
 * The data is invented and labelled "Ví dụ"; it is decorative, so hidden from screen readers.
 */
export function HeroArt() {
  return (
    <div aria-hidden="true" className="relative mx-auto w-full max-w-[460px] select-none py-6">
      <span className="absolute inset-x-6 top-0 bottom-10 rounded-[40px] bg-navy" />
      <span className="absolute -top-2 right-2 size-16 rounded-full border-4 border-dashed border-highlight/70" />

      <div className="relative mx-6 mt-8 rounded-2xl bg-white p-5 shadow-[0_20px_50px_rgb(29_59_83/0.25)]">
        <span className="absolute -top-3 left-5 rounded-full bg-highlight px-2.5 py-0.5 text-[11px] font-bold text-heading">Ví dụ hồ sơ</span>
        <div className="flex items-center gap-3">
          <span className="flex size-12 items-center justify-center rounded-full bg-accent text-lg font-bold text-primary">H</span>
          <div className="min-w-0">
            <p className="flex items-center gap-1.5 font-bold text-heading">Nguyễn Minh Hà <BadgeCheck className="size-4 text-success" /></p>
            <p className="text-xs text-muted-foreground">Hạng 2 · Đã duyệt hồ sơ</p>
          </div>
        </div>
        <div className="mt-3 flex flex-wrap gap-1.5">
          {["Toán THCS", "Toán THPT", "Vật lý THCS"].map((s) => <span key={s} className="rounded-md bg-muted px-2 py-0.5 text-xs font-medium text-heading">{s}</span>)}
        </div>
        <div className="mt-3 flex flex-wrap gap-x-4 gap-y-1 text-xs text-muted-foreground">
          <span className="flex items-center gap-1"><Monitor className="size-3.5" /> Online, trực tiếp</span>
          <span className="flex items-center gap-1"><MapPin className="size-3.5" /> Cầu Giấy, Hà Nội</span>
        </div>
        <p className="mt-4 text-xs font-semibold text-heading">Lịch rảnh trong tuần</p>
        <div className="mt-2 grid grid-cols-7 gap-1 text-center text-[10px] text-muted-foreground">
          {DAYS.map((d) => <span key={d}>{d}</span>)}
          {[0, 1, 2].flatMap((row) => DAYS.map((d, i) => (
            <span key={`${d}${row}`} className={`h-4 rounded ${FREE.has(`${i}-${row}`) ? "bg-primary" : "bg-muted"}`} />
          )))}
        </div>
        <span className="mt-4 flex h-9 items-center justify-center rounded-lg bg-primary text-sm font-semibold text-white">Gửi yêu cầu học</span>
      </div>

      <div className="relative -mt-4 ml-auto mr-0 flex w-fit items-center gap-3 rounded-xl bg-white px-3 py-2 shadow-lg">
        <span className="flex size-9 items-center justify-center rounded-full bg-highlight text-heading"><CalendarCheck className="size-5" /></span>
        <span className="grid text-xs text-muted-foreground"><span className="text-sm font-semibold text-heading">Đã gửi yêu cầu học</span>Lịch được giữ 24 giờ chờ gia sư</span>
      </div>
    </div>
  );
}
