import { DoHomework } from "@/features/coursework/homework/do-homework";
import { getSession } from "@/lib/server-session";

export default async function Page({ params }: { params: Promise<{ id: string }> }) {
  return <DoHomework id={(await params).id} accountId={(await getSession())?.accountId ?? ""} />;
}
