import { notFound } from "next/navigation";
import { PrintView } from "@/features/assessment/export/print-view";

/** Outside the workspace: on paper there is no menu. */
export default async function Page({ params, searchParams }: { params: Promise<{ from: string; id: string }>; searchParams: Promise<{ kind?: string; code?: string }> }) {
  const { from, id } = await params, { kind, code } = await searchParams;
  if (from !== "exams" && from !== "drafts") notFound();
  return <PrintView of={`${from}/${id}`} kind={kind === "KEY" ? "KEY" : "STUDENT"} code={code} />;
}
