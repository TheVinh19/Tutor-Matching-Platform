"use client";
import { useRef, useState, useSyncExternalStore } from "react";
import { ErrorBox, useAction } from "@/components/common";
import { Button } from "@/components/ui/button";
import { useCatalog } from "@/features/tutors/catalog";
import { api } from "@/lib/api";
import { bookingKey } from "@/lib/keep";
import type { PublicTutor } from "@/types/api";
import { useTuition } from "./fee";
import { RequestDialog } from "./request-dialog";
import { requestFlow, type Renewal, type RequestFlow } from "./request-flow";

/** P09: opens the booking steps to continue a period: same tutor, subject and mode. Give it a key per period. */
export function RenewButton({ renewal }: { renewal: Renewal }) {
  const [ready, setReady] = useState<{ tutor: PublicTutor; flow: RequestFlow } | null>(null);
  const { pending, error, run } = useAction();
  const opener = useRef<HTMLButtonElement>(null);

  const open = () => ready ? ready.flow.open() : void run(async () => {
    const tutor = await api<PublicTutor>(`/v1/tutors/${renewal.plan.tutorId}`);
    const flow = requestFlow({ tutor, call: api, renew: renewal, draftKey: bookingKey(renewal.plan.learnerId, tutor.accountId, `renew-${renewal.plan.id}`) });
    flow.open();
    setReady({ tutor, flow });
  });
  return (
    <>
      <Button ref={opener} variant="outline" disabled={pending} onClick={open}>{pending ? "Đang mở…" : "Gia hạn kỳ học"}</Button>
      <ErrorBox error={error} />
      {ready && <Renew {...ready} opener={opener} />}
    </>
  );
}

function Renew({ tutor, flow, opener }: { tutor: PublicTutor; flow: RequestFlow; opener: React.RefObject<HTMLButtonElement | null> }) {
  const state = useSyncExternalStore(flow.subscribe, flow.state, flow.state);
  const tuition = useTuition(tutor.accountId);
  const { subject, level, area } = useCatalog();
  return <RequestDialog tutor={tutor} names={{ subject, level, area }} tuition={tuition} state={state} flow={flow} opener={opener} />;
}
