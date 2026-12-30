import { TutorDetail } from "@/features/tutors/tutor-detail";
import { getSession } from "@/lib/server-session";

export default async function Page({ params }: { params: Promise<{ id: string }> }) {
  const { id } = await params;
  const session = await getSession();
  // The key keeps a booking draft with the tutor and the account it was made for.
  return <div className="mx-auto max-w-6xl px-4 py-8"><TutorDetail key={`${session?.accountId}:${id}`} id={id} account={session && { accountId: session.accountId, role: session.role }} /></div>;
}
