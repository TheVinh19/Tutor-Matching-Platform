import { TutorExams } from "@/features/assessment/tutor-exams";

export default async function Page({ searchParams }: { searchParams: Promise<{ tab?: string }> }) {
  return <TutorExams tab={(await searchParams).tab} />;
}
