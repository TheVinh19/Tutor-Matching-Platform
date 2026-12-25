import { PageTitle } from "@/components/common";
import { FaqBrowser } from "@/features/care/faq-browser";

export const metadata = { title: "Trợ giúp · Lumi" };
// Read SUPPORT_EMAIL at request time, like the login page does with its settings.
export const dynamic = "force-dynamic";

/** For everybody, signed in or not. */
export default function Page() {
  const email = process.env.SUPPORT_EMAIL?.trim();
  return (
    <div className="mx-auto grid max-w-3xl gap-6 px-4 py-8">
      <div>
        <PageTitle title="Trợ giúp" description="Câu trả lời cho các câu hỏi thường gặp về Lumi." />
        <FaqBrowser />
      </div>
      <section className="grid gap-1 rounded-xl border bg-white p-4 text-sm">
        <h2 className="font-semibold text-heading">Cần nhân viên hỗ trợ?</h2>
        <p>Đăng nhập rồi mở mục Hỗ trợ để nhắn cho nhân viên và theo dõi yêu cầu.</p>
        {email && <p>Không đăng nhập được hoặc tài khoản bị hạn chế: gửi email tới <a href={`mailto:${email}`} className="text-primary underline wrap-anywhere">{email}</a>.</p>}
        <p className="text-muted-foreground">Giờ hỗ trợ: 08:00–17:00, thứ 2 đến thứ 7.</p>
      </section>
    </div>
  );
}
