import { SupportAdmin } from "@/features/admin/support-admin";
import { getSession } from "@/lib/server-session";

export default async function Page() {
  return <SupportAdmin me={(await getSession())?.accountId ?? ""} />;
}
