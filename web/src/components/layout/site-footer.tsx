import Link from "next/link";
import { Logo } from "@/components/layout/logo";

const COLUMNS: [string, [string, string][]][] = [
  ["Khám phá", [["/", "Trang chủ"], ["/tutors", "Tìm gia sư"], ["/help", "Trợ giúp"]]],
  ["Tài khoản", [["/login", "Đăng nhập"], ["/register", "Đăng ký"], ["/register?role=TUTOR", "Trở thành gia sư"]]],
];

export function SiteFooter() {
  return (
    <footer className="border-t-4 border-highlight bg-navy text-white/80">
      <div className="mx-auto grid max-w-6xl gap-8 px-4 py-10 md:grid-cols-[2fr_1fr_1fr]">
        <div className="grid content-start gap-3">
          <Logo inverse />
          <p className="max-w-sm text-sm">Nền tảng kết nối gia sư: tìm đúng người, học theo kế hoạch, theo dõi tiến bộ.</p>
        </div>
        {COLUMNS.map(([title, links]) => (
          <div key={title} className="grid content-start gap-2 text-sm">
            <p className="font-semibold text-white">{title}</p>
            {links.map(([href, label]) => <Link key={label} href={href} className="w-fit hover:text-white hover:underline">{label}</Link>)}
          </div>
        ))}
      </div>
      <p className="border-t border-white/10 py-4 text-center text-xs">© 2026 Lumi</p>
    </footer>
  );
}
