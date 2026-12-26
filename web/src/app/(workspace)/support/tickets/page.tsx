import { Suspense } from "react";
import { SupportDesk } from "@/features/care/support-desk";
import { getSession } from "@/lib/server-session";

export default async function Page() {
  return <Suspense><SupportDesk me={(await getSession())?.accountId ?? ""} /></Suspense>;
}
