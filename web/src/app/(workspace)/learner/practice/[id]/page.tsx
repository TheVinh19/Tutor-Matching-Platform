import { PracticeRun } from "@/features/assessment/practice-run";

export default async function Page({ params }: { params: Promise<{ id: string }> }) {
  return <PracticeRun id={(await params).id} />;
}
