import Link from "next/link";
import { buttonVariants } from "@/components/ui/button";
import { PageTitle } from "@/components/common";
import { PlansList } from "@/features/booking/plans-list";
import { Greeting } from "@/features/identity/greeting";
import { RestrictionBanner } from "@/features/disputes/restriction-banner";

export default function Page() {
  return (
    <>
      <PageTitle title={<Greeting />} description="Theo dõi yêu cầu học và kế hoạch bạn đứng tên.">
        <Link href="/tutors" className={buttonVariants()}>Tìm gia sư</Link>
      </PageTitle>
      <RestrictionBanner />
      <PlansList showStats base="/learner" title="Kế hoạch học của bạn" emptyText="Chưa có yêu cầu nào. Hãy tìm gia sư và gửi yêu cầu học." />
    </>
  );
}
