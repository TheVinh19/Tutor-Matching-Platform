import { SessionLink } from "@/features/booking/plan/session-link";

export default async function Page({ params }: { params: Promise<{ id: string }> }) {
  return <SessionLink id={(await params).id} base="/learner" />;
}
