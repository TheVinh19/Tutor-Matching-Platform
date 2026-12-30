import { Suspense } from "react";
import { LoginForm } from "@/features/identity/login-form";

export const metadata = { title: "Đăng ký · Lumi" };
// Read DEMO_PASSWORD at request time; a static build would bake in whatever the build machine had.
export const dynamic = "force-dynamic";

export default function RegisterPage() {
  // Demo mode only (mục 3 mock login): the shared demo password is meant to be public on this page.
  return (
    <Suspense>
      <LoginForm register demoPassword={process.env.DEMO_PASSWORD || null} facebookAppId={process.env.FACEBOOK_APP_ID?.trim()} googleClientId={process.env.GOOGLE_CLIENT_ID?.trim()} />
    </Suspense>
  );
}
