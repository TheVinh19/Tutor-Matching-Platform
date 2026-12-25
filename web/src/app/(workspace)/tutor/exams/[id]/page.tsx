import { TutorExam } from "@/features/assessment/tutor-exam";

export default async function Page({ params }: { params: Promise<{ id: string }> }) {
  return <TutorExam id={(await params).id} />;
}
