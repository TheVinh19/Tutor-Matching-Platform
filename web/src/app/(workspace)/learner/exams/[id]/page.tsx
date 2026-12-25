import { TakeExam } from "@/features/assessment/take-exam";
import { getSession } from "@/lib/server-session";

export default async function Page({ params }: { params: Promise<{ id: string }> }) {
  return <TakeExam id={(await params).id} accountId={(await getSession())?.accountId ?? ""} />;
}
