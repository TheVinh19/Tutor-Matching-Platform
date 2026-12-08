import { EmailForm } from "@/features/identity/email-form";

export const metadata = { title: "Quên mật khẩu · Lumi" };

export default function ForgotPasswordPage() {
  return <EmailForm mode="forgot" />;
}
