import { TutorDetail } from "@/features/tutors/tutor-detail";
import { getSession } from "@/lib/server-session";

export default async function Page({ params }: { params: Promise<{ id: string }> }) {
  const { id } = await params;
  const session = await getSession();
  return <div className="mx-auto max-w-6xl px-4 py-8"><TutorDetail id={id} role={session?.role ?? null} /></div>;
}
