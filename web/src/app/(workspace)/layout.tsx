import { redirect } from "next/navigation";
import { WorkspaceShell } from "@/components/layout/workspace-shell";
import { getSession } from "@/lib/server-session";

export default async function WorkspaceLayout({ children }: { children: React.ReactNode }) {
  const s = await getSession();
  if (!s) redirect("/login");
  return <WorkspaceShell email={s.email} role={s.role}>{children}</WorkspaceShell>;
}
