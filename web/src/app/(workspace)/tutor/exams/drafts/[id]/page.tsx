import { Composer } from "@/features/assessment/composer/composer";
import { getSession } from "@/lib/server-session";

export default async function Page({ params }: { params: Promise<{ id: string }> }) {
  const { id } = await params;
  return <Composer key={id} id={id} accountId={(await getSession())?.accountId ?? ""} />;
}
