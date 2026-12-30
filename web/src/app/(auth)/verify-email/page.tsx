import { EmailForm } from "@/features/identity/email-form";

export const metadata = { title: "Xác minh email · Lumi" };

export default async function VerifyEmailPage({ searchParams }: {
  searchParams: Promise<{ email?: string | string[]; sentAt?: string; next?: string | string[] }>;
}) {
  const { email, sentAt, next } = await searchParams;
  return <EmailForm mode="verify" initialEmail={typeof email === "string" ? email : ""} sentAt={Number(sentAt) || 0} next={typeof next === "string" ? next : undefined} />;
}
