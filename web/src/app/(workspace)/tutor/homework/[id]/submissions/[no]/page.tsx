import { GradePage } from "@/features/coursework/grading/grade-page";

export default async function Page({ params }: { params: Promise<{ id: string; no: string }> }) {
  const { id, no } = await params;
  return <GradePage key={no} id={id} no={Number(no)} />;
}
