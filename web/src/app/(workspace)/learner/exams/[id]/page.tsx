import { TakeExam } from "@/features/assessment/take-exam";

export default async function Page({ params }: { params: Promise<{ id: string }> }) {
  return <TakeExam id={(await params).id} />;
}
