import { PageTitle } from "@/components/common";
import { CaseBox } from "@/features/disputes/case-box";

export default async function Page({ params }: { params: Promise<{ id: string }> }) {
  return (
    <>
      <PageTitle title="Vụ việc" description="Nội dung, bằng chứng của hai bên và kết luận." />
      <CaseBox path={`/v1/bookings/cases/${(await params).id}`} viewer="LEARNER" />
    </>
  );
}
