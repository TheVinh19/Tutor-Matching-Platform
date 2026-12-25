"use client";
import { ErrorBox, Skeleton } from "@/components/common";
import { ProfileHeader } from "@/components/profile-header";
import { AiConsentCard } from "@/features/ai/ai-consent";
import { AccountInfo } from "@/features/identity/account-info";
import { RefundAccount } from "@/features/payments/refund-account";
import { useLoad } from "@/hooks/use-load";
import type { Me } from "@/types/api";

/** /learner/profile: the account holder, who may be a parent renting a tutor for a child. */
export function LearnerProfile() {
  const { data: me, error, reload } = useLoad<Me>("/v1/identity/me");
  return (
    <div className="grid gap-4">
      <ErrorBox error={error} onRetry={() => void reload()} />
      {!me && !error && <><span role="status" className="sr-only">Đang tải hồ sơ…</span><Skeleton className="h-24" /><Skeleton className="h-72" /></>}
      {me && (
        <>
          <ProfileHeader name={me.fullName ?? me.username ?? me.email} title="Tài khoản của bạn" description="Hồ sơ học sinh" />
          <AccountInfo me={me} reload={reload} />
          <RefundAccount />
          <AiConsentCard role="LEARNER" />
        </>
      )}
    </div>
  );
}
