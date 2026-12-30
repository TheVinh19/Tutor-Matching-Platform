import { PublicHeader } from "@/components/layout/public-header";
import { SiteFooter } from "@/components/layout/site-footer";
import { getSession } from "@/lib/server-session";

export default async function PublicLayout({ children }: { children: React.ReactNode }) {
  const s = await getSession();
  // Only email and role go to the client; the token stays in the httpOnly cookie.
  return (
    <>
      <PublicHeader account={s && { accountId: s.accountId, email: s.email, role: s.role }} demoPassword={process.env.DEMO_PASSWORD || null} facebookAppId={process.env.FACEBOOK_APP_ID?.trim()} googleClientId={process.env.GOOGLE_CLIENT_ID?.trim()} />
      <main>{children}</main>
      <SiteFooter signedIn={!!s} />
    </>
  );
}
