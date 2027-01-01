import { TrialView } from "@/features/trials/trial-view";

export default async function Page({ params }: { params: Promise<{ id: string }> }) {
  const { id } = await params;
  return <TrialView key={id} id={id} role="LEARNER" />;
}
