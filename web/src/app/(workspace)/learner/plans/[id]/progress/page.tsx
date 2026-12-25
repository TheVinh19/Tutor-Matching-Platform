import { Progress } from "@/features/assessment/progress";

export default async function Page({ params }: { params: Promise<{ id: string }> }) {
  return <Progress planId={(await params).id} base="/learner" />;
}
