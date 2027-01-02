import { LessonTemplate } from "@/features/coursework/lessons/lesson-template";

export default async function Page({ params }: { params: Promise<{ id: string }> }) {
  return <LessonTemplate id={(await params).id} />;
}
