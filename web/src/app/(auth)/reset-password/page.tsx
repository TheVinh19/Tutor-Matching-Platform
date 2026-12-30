import { EmailForm } from "@/features/identity/email-form";

export const metadata = { title: "Đặt lại mật khẩu · Lumi" };

export default async function ResetPasswordPage({ searchParams }: {
  searchParams: Promise<{ email?: string | string[]; next?: string | string[] }>;
}) {
  const { email, next } = await searchParams;
  return <EmailForm mode="reset" initialEmail={typeof email === "string" ? email : ""} next={typeof next === "string" ? next : undefined} />;
}
