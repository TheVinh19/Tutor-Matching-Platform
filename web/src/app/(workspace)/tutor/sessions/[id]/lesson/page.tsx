import { SessionLessonPage } from "@/features/coursework/lessons/session-lesson";

export default async function Page({ params }: { params: Promise<{ id: string }> }) {
  return <SessionLessonPage id={(await params).id} />;
}
