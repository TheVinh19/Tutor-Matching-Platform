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
import { useReach } from "@/features/places/reach";
import { useStudyPlace } from "@/features/places/study-place";
import { backToList } from "@/features/tutors/list-return";
import { parseSearch } from "@/features/tutors/search-params";
import { api } from "@/lib/api";
import { bookingKey } from "@/lib/keep";
import type { Session } from "@/lib/session";
import { cn } from "@/lib/utils";
import { SESSION } from "@/lib/week";
import type { PublicTutor } from "@/types/api";
import { TrialOffer } from "@/features/trials/trial-offer";
import { RequestDialog } from "./request-dialog";
import { PriceSummary, useTuition, type Tuition } from "./fee";
import { modesOf, requestFlow } from "./request-flow";
import type { Names } from "./step-subject";
import { priceFrom } from "./tuition";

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
          {!account ? <Guest tutor={tutor} tuition={tuition} />
            : account.role === "LEARNER" ? <Book tutor={tutor} names={names} tuition={tuition} accountId={account.accountId} />
            : <NotLearner account={account} tutorId={tutor.accountId} />}
          <TrialOffer tutor={tutor} names={names} role={account?.role ?? null} />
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
  const data = useReach(tutor.accountId, place); // failing only leaves the line out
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

function Guest({ tutor, tuition }: { tutor: PublicTutor; tuition: Tuition }) {
  const link = useRef<HTMLAnchorElement>(null);
  const href = authLink("/login", { next: bookingPath(tutor.accountId) });
  return (
    <>
      <Link ref={link} href={href} className={buttonVariants({ size: "lg" })}>Đặt lịch học</Link>
      <BottomBar button={link} tuition={tuition}><Link href={href} className={buttonVariants({ size: "lg" })}>Đặt lịch học</Link></BottomBar>
    </>
  );
}

/** Keeps the price and the button at hand on a phone or tablet while the one in the card (button) is out of view. A computer keeps the whole card in view. */
function BottomBar({ button, tuition, children }: { button: React.RefObject<HTMLElement | null>; tuition: Tuition; children: React.ReactNode }) {
  const [away, setAway] = useState(false);
  useEffect(() => {
    const seen = new IntersectionObserver(([e]) => setAway(!e.isIntersecting), { rootMargin: "-64px 0px 0px" }); // under the page header
    if (button.current) seen.observe(button.current);
    return () => seen.disconnect();
  }, [button]);
  if (!away) return null;
  return (
    // globals.css leaves room for it under the footer.
    <div data-bottom-bar className="fixed inset-x-0 bottom-0 z-20 flex items-center justify-between gap-3 border-t bg-white px-4 pt-3 pb-[max(env(safe-area-inset-bottom),0.75rem)] shadow-[0_-4px_16px_rgb(29_59_83/0.08)] lg:hidden">
      <span className="min-w-0 text-sm font-semibold text-heading tabular-nums">{tuition.data && <><span className="block text-xs font-normal text-muted-foreground">Học phí dự kiến</span>{priceFrom(tuition.data)}</>}</span>
      {children}
    </div>
  );
}

/** Mounted once per tutor and account (see the key on TutorDetail), and so is the draft. */
function Book({ tutor, names, tuition, accountId }: { tutor: PublicTutor; names: Names; tuition: Tuition; accountId: string }) {
  const [flow] = useState(() => requestFlow({
    tutor, call: api, draftKey: bookingKey(accountId, tutor.accountId, "new"),
    looked: parseSearch(new URLSearchParams(backToList(tutor.accountId).split("?")[1])).filters,
  }));
  // The button in the card, until the one in the bottom bar is used: the dialog gives the focus back to the one that opened it.
  const opener = useRef<HTMLButtonElement>(null);
  const card = useRef<HTMLButtonElement>(null);
  const open = (e: React.MouseEvent<HTMLButtonElement>) => { opener.current = e.currentTarget; flow.open(); };
  const state = useSyncExternalStore(flow.subscribe, flow.state, flow.state);
  // Back from signing in to book. The mark goes at once, so a reload or the back button does not open the dialog again.
  useEffect(() => {
    const url = new URL(window.location.href);
    if (url.searchParams.get("book") !== "1") return;
    opener.current = card.current;
    url.searchParams.delete("book");
    window.history.replaceState(null, "", url);
    flow.open();
  }, [flow]);
  return (
    <>
      <Button ref={card} size="lg" onClick={open}>Đặt lịch học</Button>
      {!state.open && state.reached > 1 && <p className="text-center text-xs text-muted-foreground">Thông tin bạn đang chọn dở vẫn được giữ.</p>}
      <RequestDialog tutor={tutor} names={names} tuition={tuition} state={state} flow={flow} opener={opener} />
      <BottomBar button={card} tuition={tuition}><Button size="lg" onClick={open}>Đặt lịch học</Button></BottomBar>
    </>
  );
}
