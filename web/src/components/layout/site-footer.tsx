"use client";
import Link from "next/link";
import { Logo } from "@/components/layout/logo";
import { authLink } from "@/features/identity/auth-flow";
import { useHere } from "@/hooks/use-here";

/** signedIn: the account links then lead to one's own area, not back to this page. */
export function SiteFooter({ signedIn }: { signedIn: boolean }) {
  const here = useHere();
  const next = signedIn ? null : here;
  const columns: [string, [string, string][]][] = [
    ["Khám phá", [["/", "Trang chủ"], ["/tutors", "Tìm gia sư"], ["/help", "Trợ giúp"]]],
    ["Tài khoản", [[authLink("/login", { next }), "Đăng nhập"], [authLink("/register", { next }), "Đăng ký"], [authLink("/register", { next, role: "TUTOR" }), "Trở thành gia sư"]]],
  ];
  return (
    <footer className="border-t-4 border-highlight bg-navy text-white/80">
      <div className="mx-auto grid max-w-6xl gap-8 px-4 py-10 md:grid-cols-[2fr_1fr_1fr]">
        <div className="grid content-start gap-3">
          <Logo inverse />
          <p className="max-w-sm text-sm">Nền tảng kết nối gia sư: tìm đúng người, học theo kế hoạch, theo dõi tiến bộ.</p>
        </div>
        {columns.map(([title, links]) => (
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
