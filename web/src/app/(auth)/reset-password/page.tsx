import { EmailForm } from "@/features/identity/email-form";

export const metadata = { title: "Đặt lại mật khẩu · Lumi" };

export default async function ResetPasswordPage({ searchParams }: {
  searchParams: Promise<{ email?: string | string[] }>;
}) {
  const { email } = await searchParams;
  return <EmailForm mode="reset" initialEmail={typeof email === "string" ? email : ""} />;
}
