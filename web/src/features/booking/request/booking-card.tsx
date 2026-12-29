"use client";
import { useRef, useState, useSyncExternalStore } from "react";
import Link from "next/link";
import { Clock, MapPin, Monitor, Wallet } from "lucide-react";
import { Button, buttonVariants } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { MODE_LABEL } from "@/config/labels";
import { api } from "@/lib/api";
import type { Role } from "@/lib/session";
import { cn } from "@/lib/utils";
import { SESSION } from "@/lib/week";
import type { PublicTutor } from "@/types/api";
import { RequestDialog } from "./request-dialog";
import { PriceSummary, useTuition, type Tuition } from "./fee";
import { modesOf, requestFlow } from "./request-flow";
import type { Names } from "./step-subject";

/** What a learner weighs before booking, and the button that opens the steps. calendarId: the free time further down the page. */
export function BookingCard({ tutor, names, role, calendarId }: { tutor: PublicTutor; names: Names; role: Role | null; calendarId: string }) {
  const modes = modesOf(tutor);
  const tuition = useTuition(tutor.accountId);
  const facts = [
    [Wallet, "Học phí dự kiến", <PriceSummary key="price" tuition={tuition} />],
    [Clock, "Thời lượng", `${SESSION / 60} tiếng mỗi buổi`],
    [Monitor, "Hình thức", modes.map((m) => MODE_LABEL[m]).join(", ")],
    ...(modes.includes("OFFLINE") && tutor.areaCodes.length > 0 ? [[MapPin, "Khu vực", tutor.areaCodes.map(names.area).join("; ")] as const] : []),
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
          {role === "LEARNER" ? <Book tutor={tutor} names={names} tuition={tuition} /> : (
            <>
              <p>Đăng nhập bằng tài khoản Học sinh để gửi yêu cầu học.</p>
              {!role && <Link href={`/login?next=/tutors/${tutor.accountId}`} className={buttonVariants({ size: "lg" })}>Đăng nhập</Link>}
            </>
          )}
          <a href={`#${calendarId}`} className={cn(buttonVariants({ variant: "outline", size: "lg" }))}>Xem lịch trống</a>
        </div>
        <p className="text-xs text-muted-foreground">
          Gửi yêu cầu chưa phải trả tiền. Học phí chính thức được xác định khi gia sư nhận yêu cầu; bạn có tối đa 24 giờ để thanh toán, chốt lịch.
        </p>
      </CardContent>
    </Card>
  );
}

/** Mounted once per tutor and account (see the key on TutorDetail), and so is the draft. */
function Book({ tutor, names, tuition }: { tutor: PublicTutor; names: Names; tuition: Tuition }) {
  const [flow] = useState(() => requestFlow({ tutor, call: api }));
  const opener = useRef<HTMLButtonElement>(null);
  const state = useSyncExternalStore(flow.subscribe, flow.state, flow.state);
  return (
    <>
      <Button ref={opener} size="lg" onClick={flow.open}>Đặt lịch học</Button>
      {!state.open && state.reached > 1 && <p className="text-center text-xs text-muted-foreground">Thông tin bạn đang chọn dở vẫn được giữ.</p>}
      <RequestDialog tutor={tutor} names={names} tuition={tuition} state={state} flow={flow} opener={opener} />
    </>
  );
}
