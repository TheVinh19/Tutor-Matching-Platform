"use client";
import { useEffect, useRef, useState, useSyncExternalStore } from "react";
import Link from "next/link";
import { Clock, MapPin, Monitor, Wallet } from "lucide-react";
import { Button, buttonVariants } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { ROLE_WORD } from "@/components/layout/nav-config";
import { useSignOut } from "@/components/layout/sign-out";
import { MODE_LABEL } from "@/config/labels";
import { authLink, bookingPath } from "@/features/identity/auth-flow";
import { fmtKm, teachesAt } from "@/features/places/place";
import { useStudyPlace } from "@/features/places/study-place";
import { request } from "@/features/tutors/search-params";
import { useLoad } from "@/hooks/use-load";
import { api } from "@/lib/api";
import { bookingKey } from "@/lib/keep";
import type { Session } from "@/lib/session";
import { cn } from "@/lib/utils";
import { SESSION } from "@/lib/week";
import type { PublicTutor } from "@/types/api";
import { RequestDialog } from "./request-dialog";
import { PriceSummary, useTuition, type Tuition } from "./fee";
import { modesOf, requestFlow } from "./request-flow";
import type { Names } from "./step-subject";

export type Account = Pick<Session, "accountId" | "role">;

/** What a learner weighs before booking, and the button that opens the steps. calendarId: the free time further down the page. */
export function BookingCard({ tutor, names, account, calendarId }: { tutor: PublicTutor; names: Names; account: Account | null; calendarId: string }) {
  const modes = modesOf(tutor);
  const tuition = useTuition(tutor.accountId);
  const facts = [
    [Wallet, "Học phí dự kiến", <PriceSummary key="price" tuition={tuition} />],
    [Clock, "Thời lượng", `${SESSION / 60} tiếng mỗi buổi`],
    [Monitor, "Hình thức", modes.map((m) => MODE_LABEL[m]).join(", ")],
    ...(teachesAt(tutor) ? [[MapPin, "Khu vực dạy trực tiếp", <Reach key="reach" tutor={tutor} />] as const] : []),
  ] as const;
  return (
    <Card>
      <CardHeader><CardTitle className="text-lg font-semibold text-heading">Học với {tutor.fullName}</CardTitle></CardHeader>
      <CardContent className="grid gap-4">
        <dl className="grid gap-3">
          {facts.map(([Icon, label, value]) => (
            <div key={label} className="grid grid-cols-[1.25rem_1fr] gap-x-2.5">
              <Icon className="mt-0.5 size-5 text-primary" aria-hidden />
              <div><dt className="text-xs text-muted-foreground">{label}</dt><dd className="font-medium">{value}</dd></div>
            </div>
          ))}
        </dl>
        <div className="grid gap-2">
          {!account ? <Link href={authLink("/login", { next: bookingPath(tutor.accountId) })} className={buttonVariants({ size: "lg" })}>Đặt lịch học</Link>
            : account.role === "LEARNER" ? <Book tutor={tutor} names={names} tuition={tuition} accountId={account.accountId} />
            : <NotLearner account={account} tutorId={tutor.accountId} />}
          <a href={`#${calendarId}`} className={cn(buttonVariants({ variant: "outline", size: "lg" }))}>Xem lịch trống</a>
        </div>
        <p className="text-xs text-muted-foreground">
          Gửi yêu cầu chưa phải trả tiền. Học phí chính thức được xác định khi gia sư nhận yêu cầu; bạn có tối đa 24 giờ để thanh toán, chốt lịch.
        </p>
      </CardContent>
    </Card>
  );
}

/** The ward of the tutor and, for a learner who chose where to study, whether the tutor comes there. */
function Reach({ tutor }: { tutor: PublicTutor }) {
  const place = useStudyPlace();
  const { path, form } = request(`/v1/tutors/${tutor.accountId}/travel`, "", place);
  const { data } = useLoad<{ set: boolean; within: boolean | null; km: number | null }>(place ? path : null, form); // failing only leaves the line out
  return (
    <>
      {teachesAt(tutor)}
      {place && data?.set && (
        <span className={cn("block text-sm font-normal", data.within ? "text-success" : "text-warning")}>
          {fmtKm(data.km!)} (đường thẳng) từ nơi học bạn chọn, {data.within ? "gia sư nhận dạy tới đó" : "ngoài phạm vi gia sư nhận dạy"}
        </span>
      )}
    </>
  );
}

/** The backend refuses a booking from any other role, so say it before the steps are filled in. */
function NotLearner({ account: { accountId, role }, tutorId }: { account: Account; tutorId: string }) {
  const button = useRef<HTMLButtonElement>(null);
  const { signOut, pending, dialog } = useSignOut(accountId, { to: authLink("/login", { next: bookingPath(tutorId) }), focusAfter: () => button.current });
  return (
    <>
      <p>Bạn đang dùng tài khoản {ROLE_WORD[role]}. Chỉ tài khoản học sinh đặt được lịch học.</p>
      <Button ref={button} size="lg" disabled={pending} onClick={() => void signOut()}>Đổi sang tài khoản khác</Button>
      {dialog}
    </>
  );
}

/** Mounted once per tutor and account (see the key on TutorDetail), and so is the draft. */
function Book({ tutor, names, tuition, accountId }: { tutor: PublicTutor; names: Names; tuition: Tuition; accountId: string }) {
  const [flow] = useState(() => requestFlow({ tutor, call: api, draftKey: bookingKey(accountId, tutor.accountId, "new") }));
  const opener = useRef<HTMLButtonElement>(null);
  const state = useSyncExternalStore(flow.subscribe, flow.state, flow.state);
  // Back from signing in to book. The mark goes at once, so a reload or the back button does not open the dialog again.
  useEffect(() => {
    const url = new URL(window.location.href);
    if (url.searchParams.get("book") !== "1") return;
    url.searchParams.delete("book");
    window.history.replaceState(null, "", url);
    flow.open();
  }, [flow]);
  return (
    <>
      <Button ref={opener} size="lg" onClick={flow.open}>Đặt lịch học</Button>
      {!state.open && state.reached > 1 && <p className="text-center text-xs text-muted-foreground">Thông tin bạn đang chọn dở vẫn được giữ.</p>}
      <RequestDialog tutor={tutor} names={names} tuition={tuition} state={state} flow={flow} opener={opener} />
    </>
  );
}
