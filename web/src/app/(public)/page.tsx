import Link from "next/link";
import { CalendarCheck, Search, ShieldCheck } from "lucide-react";
import { buttonVariants } from "@/components/ui/button";
import { HomeTop } from "@/features/home/home-top";
import { getSession } from "@/lib/server-session";
import { cn } from "@/lib/utils";

const FEATURES = [
  { icon: Search, title: "Tìm đúng gia sư", text: "Lọc theo môn, cấp học, Hạng, hình thức, địa bàn và lịch rảnh." },
  { icon: CalendarCheck, title: "Đặt lịch rõ ràng", text: "Ca 120 phút, hệ thống tự kiểm tra trùng lịch và giữ chỗ 24 giờ." },
  { icon: ShieldCheck, title: "Hồ sơ đã duyệt", text: "Chỉ gia sư được admin duyệt mới xuất hiện trong tìm kiếm." },
];

export default async function Home() {
  const session = await getSession();
  return (
    <div className="pb-16">
      <HomeTop />
      <section className="mx-auto grid max-w-6xl gap-4 px-4 pt-16 sm:grid-cols-3">
        {FEATURES.map(({ icon: Icon, title, text }) => (
          <div key={title} className="rounded-xl border bg-card p-6">
            <span className="flex size-12 items-center justify-center rounded-xl bg-accent text-primary"><Icon className="size-6" aria-hidden /></span>
            <h2 className="mt-4 font-semibold text-heading">{title}</h2>
            <p className="mt-1 text-sm text-muted-foreground">{text}</p>
          </div>
        ))}
      </section>
      {!session && (
        <section className="mx-auto max-w-6xl px-4 pt-16">
          <div className="relative flex flex-wrap items-center justify-between gap-6 overflow-hidden rounded-2xl bg-navy px-8 py-10 text-white">
            <span aria-hidden className="absolute -top-20 -right-16 size-64 rounded-full bg-white/5" />
            <div className="relative">
              <h2 className="text-2xl font-bold">Bạn muốn dạy kèm cùng Lumi?</h2>
              <p className="mt-2 text-white/80">Khai hồ sơ, chờ duyệt rồi nhận học sinh.</p>
            </div>
            <Link href="/register" className={cn(buttonVariants({ size: "lg" }), "relative bg-white text-primary hover:bg-white/90")}>Trở thành gia sư</Link>
          </div>
        </section>
      )}
    </div>
  );
}
