import Link from "next/link";
import { CalendarCheck, GraduationCap, Search, TrendingUp } from "lucide-react";
import { buttonVariants } from "@/components/ui/button";
import { HomeTop } from "@/features/home/home-top";
import { SectionHeading } from "@/features/home/section-heading";
import { getSession } from "@/lib/server-session";
import { cn } from "@/lib/utils";

const STEPS = [
  { icon: Search, title: "Tìm đúng gia sư", text: "Lọc theo môn, cấp học, Hạng, hình thức, vị trí và lịch rảnh. Chỉ gia sư được admin duyệt mới xuất hiện." },
  { icon: CalendarCheck, title: "Gửi yêu cầu, nhận kế hoạch", text: "Ca 120 phút, hệ thống tự kiểm tra trùng lịch và giữ chỗ 24 giờ trong lúc gia sư lập kế hoạch." },
  { icon: TrendingUp, title: "Học và theo dõi tiến bộ", text: "Xác nhận từng buổi, làm bài kiểm tra và xem bảng điểm ngay trên kế hoạch học." },
];

export default async function Home() {
  const session = await getSession();
  return (
    <div className="pb-20">
      <HomeTop />
      <section className="mx-auto max-w-6xl px-4 pt-20">
        <SectionHeading eyebrow="Cách hoạt động" title="Học với Lumi trong 3 bước" />
        <ol className="relative mt-10 grid gap-6 md:grid-cols-3">
          <span aria-hidden className="absolute top-8 right-[16%] left-[16%] hidden border-t-2 border-dashed border-primary/30 md:block" />
          {STEPS.map(({ icon: Icon, title, text }, i) => (
            <li key={title} className="relative rounded-2xl border bg-card p-6 text-center">
              <span className="relative mx-auto flex size-16 items-center justify-center rounded-2xl bg-accent text-primary">
                <Icon className="size-7" aria-hidden />
                <span className="absolute -top-2 -right-2 flex size-7 items-center justify-center rounded-full bg-primary text-xs font-bold text-white">{i + 1}</span>
              </span>
              <h3 className="mt-5 text-lg font-bold text-heading">{title}</h3>
              <p className="mt-2 text-sm text-muted-foreground">{text}</p>
            </li>
          ))}
        </ol>
      </section>
      {!session && (
        <section className="mx-auto max-w-6xl px-4 pt-20">
          <div className="relative flex flex-wrap items-center justify-between gap-6 overflow-hidden rounded-2xl bg-navy px-8 py-12 text-white">
            <span aria-hidden className="absolute -top-20 -right-16 size-64 rounded-full bg-white/5" />
            <span aria-hidden className="absolute -bottom-16 left-1/3 size-40 rounded-full border-8 border-highlight/30" />
            <div className="relative flex items-center gap-5">
              <span className="hidden size-16 shrink-0 items-center justify-center rounded-2xl bg-white/10 text-highlight sm:flex"><GraduationCap className="size-8" aria-hidden /></span>
              <div>
                <h2 className="text-2xl font-bold">Bạn muốn dạy kèm cùng Lumi?</h2>
                <p className="mt-2 text-white/80">Khai hồ sơ, chờ duyệt rồi nhận học sinh.</p>
              </div>
            </div>
            <Link href="/register?role=TUTOR" className={cn(buttonVariants({ size: "lg" }), "relative bg-white text-primary hover:bg-white/90")}>Trở thành gia sư</Link>
          </div>
        </section>
      )}
    </div>
  );
}
