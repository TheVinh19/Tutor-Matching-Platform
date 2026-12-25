import { AiConfigPage } from "@/features/ai/ai-config";

export default async function Page({ searchParams }: { searchParams: Promise<{ tab?: string }> }) {
  return <AiConfigPage tab={(await searchParams).tab} />;
}
