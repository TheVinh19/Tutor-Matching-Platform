import Link from "next/link";
import { buttonVariants } from "@/components/ui/button";
import { HomeTop } from "@/features/home/home-top";
import { SectionHeading } from "@/features/home/section-heading";
import { getSession } from "@/lib/server-session";

const STEPS = [
  ["Tìm gia sư", "Lọc theo môn, cấp học, hình thức và lịch rảnh."],
  ["Chọn buổi, gửi yêu cầu", "Gửi chưa phải trả tiền. Gia sư nhận thì Lumi giữ lịch tối đa 24 giờ để bạn thanh toán."],
  ["Học và theo dõi", "Xác nhận từng buổi 120 phút, làm bài kiểm tra và xem điểm của mình."],
];

export default async function Home() {
  const session = await getSession();
  return (
    <div className="pb-20">
      <HomeTop />
      <section className="mx-auto grid max-w-6xl gap-8 px-4 pt-16 lg:grid-cols-[1fr_1.6fr]">
        <SectionHeading title="Học với Lumi" />
        <ol className="divide-y border-y">
          {STEPS.map(([title, text], i) => (
            <li key={title} className="grid grid-cols-[2rem_1fr] gap-x-3 py-4 sm:grid-cols-[2rem_13rem_1fr]">
              <span aria-hidden className="font-serif text-xl leading-6 font-semibold text-primary">{i + 1}</span>
              <h3 className="font-semibold text-heading">{title}</h3>
              <p className="col-start-2 text-sm text-muted-foreground sm:col-start-3 sm:leading-6">{text}</p>
            </li>
          ))}
        </ol>
      </section>
      {!session && (
        <section className="mx-auto max-w-6xl px-4 pt-16">
          <div className="flex flex-wrap items-center justify-between gap-6 rounded-2xl bg-navy px-6 py-10 text-white sm:px-10">
            <div>
              <h2 className="font-serif text-3xl font-semibold">Bạn muốn dạy kèm cùng Lumi?</h2>
              <p className="mt-2 text-white/80">Khai hồ sơ, chờ duyệt rồi nhận học viên.</p>
            </div>
            <Link href="/register?role=TUTOR" className={buttonVariants({ size: "lg", className: "h-auto min-h-10 max-w-full bg-white py-1.5 text-center whitespace-normal text-primary hover:bg-white/90" })}>Trở thành gia sư</Link>
          </div>
        </section>
      )}
    </div>
  );
}
