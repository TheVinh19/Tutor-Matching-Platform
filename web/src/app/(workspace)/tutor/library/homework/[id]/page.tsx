import { HomeworkTemplate } from "@/features/coursework/homework/homework-template";

export default async function Page({ params }: { params: Promise<{ id: string }> }) {
  return <HomeworkTemplate id={(await params).id} />;
}
