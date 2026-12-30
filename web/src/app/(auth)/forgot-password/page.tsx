import { EmailForm } from "@/features/identity/email-form";

export const metadata = { title: "Quên mật khẩu · Lumi" };

export default async function ForgotPasswordPage({ searchParams }: { searchParams: Promise<{ next?: string | string[] }> }) {
  const { next } = await searchParams;
  return <EmailForm mode="forgot" next={typeof next === "string" ? next : undefined} />;
}
