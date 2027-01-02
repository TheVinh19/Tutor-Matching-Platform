import { TutorHomeworkDetail } from "@/features/coursework/homework/tutor-homework";
import { getSession } from "@/lib/server-session";

export default async function Page({ params }: { params: Promise<{ id: string }> }) {
  return <TutorHomeworkDetail id={(await params).id} accountId={(await getSession())?.accountId ?? ""} />;
}
