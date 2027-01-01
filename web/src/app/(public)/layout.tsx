import { Lora } from "next/font/google";
import { PublicHeader } from "@/components/layout/public-header";
import { SiteFooter } from "@/components/layout/site-footer";
import { getSession } from "@/lib/server-session";

// Only for the big titles of public pages (DESIGN.md, section 3), so the workspace does not load it.
const serif = Lora({ subsets: ["latin", "vietnamese"], weight: "600", style: ["normal", "italic"], variable: "--font-serif" });

export default async function PublicLayout({ children }: { children: React.ReactNode }) {
  const s = await getSession();
  // Only email and role go to the client; the token stays in the httpOnly cookie.
  return (
    <div className={serif.variable}>
      <PublicHeader account={s && { accountId: s.accountId, email: s.email, role: s.role }} demoPassword={process.env.DEMO_PASSWORD || null} facebookAppId={process.env.FACEBOOK_APP_ID?.trim()} googleClientId={process.env.GOOGLE_CLIENT_ID?.trim()} />
      <main>{children}</main>
      <SiteFooter signedIn={!!s} />
    </div>
  );
}
