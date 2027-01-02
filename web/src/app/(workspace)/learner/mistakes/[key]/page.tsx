import { MistakeDetail } from "@/features/assessment/mistakes/mistake-detail";

export default async function Page({ params }: { params: Promise<{ key: string }> }) {
  return <MistakeDetail id={(await params).key} />;
}
