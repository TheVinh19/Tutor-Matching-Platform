import { ImportPage } from "@/features/assessment/importing/import-page";
import { getSession } from "@/lib/server-session";

export default async function Page({ params }: { params: Promise<{ id: string }> }) {
  const { id } = await params;
  return <ImportPage key={id} id={id} accountId={(await getSession())?.accountId ?? ""} />;
}
