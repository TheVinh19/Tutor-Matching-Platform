import { PublicHeader } from "@/components/layout/public-header";

export default function AuthLayout({ children }: { children: React.ReactNode }) {
  return (
    <>
      <PublicHeader account={null} />
      <main className="mx-auto max-w-6xl px-4 py-8">{children}</main>
    </>
  );
}
