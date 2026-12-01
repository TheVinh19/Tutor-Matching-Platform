import { TutorResult } from "@/features/assessment/tutor-exams";

export default async function Page({ params }: { params: Promise<{ id: string }> }) {
  return <TutorResult id={(await params).id} />;
}
