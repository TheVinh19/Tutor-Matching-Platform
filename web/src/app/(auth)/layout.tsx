import { Suspense } from "react";
import { AuthShowcase } from "@/components/layout/auth-showcase";
import { PublicHeader } from "@/components/layout/public-header";

export default function AuthLayout({ children }: { children: React.ReactNode }) {
  return (
    <>
      {/* Both read the query. */}
      <Suspense><PublicHeader account={null} loginLink /></Suspense>
      <main className="mx-auto grid max-w-6xl gap-10 px-4 py-10 lg:grid-cols-[1fr_480px] lg:items-start">
        <div className="hidden lg:block"><Suspense><AuthShowcase /></Suspense></div>
        <div className="mx-auto w-full max-w-md lg:max-w-none">{children}</div>
      </main>
    </>
  );
}
