import { LessonPage } from "@/features/booking/plan/lesson-page";

export default async function Page({ params }: { params: Promise<{ id: string }> }) {
  const { id } = await params;
  return <LessonPage key={id} id={id} role="LEARNER" />;
}
