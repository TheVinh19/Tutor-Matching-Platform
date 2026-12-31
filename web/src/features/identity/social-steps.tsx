"use client";
import { useState } from "react";
import { ErrorBox } from "@/components/common";
import { ROLE_WORD } from "@/components/layout/nav-config";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { useResendWait } from "@/hooks/use-resend-wait";
import { initials } from "@/lib/utils";
import type { NewRole, Person } from "./auth-flow";
import type { Social, SocialStep } from "./use-social";

type Step<At> = { step: Extract<SocialStep, { at: At }>; social: Social };
const textLink = "font-medium text-primary hover:underline disabled:opacity-50";

const CONFIRM: Record<NewRole, { what: string; ask: string; other: string; to: NewRole }> = {
  LEARNER: { what: "Bạn sẽ tạo tài khoản học sinh để tìm gia sư và đặt lịch học.", ask: "Bạn là gia sư?", other: "Tạo tài khoản gia sư", to: "TUTOR" },
  TUTOR: { what: "Bạn sẽ tạo tài khoản gia sư. Sau đó bạn khai hồ sơ và chờ Lumi duyệt để nhận lớp.", ask: "Bạn tìm gia sư?", other: "Tạo tài khoản học sinh", to: "LEARNER" },
};

/** booking: they come to book a lesson, which only a learner can. */
export function ConfirmStep({ step: { account, role }, social, booking }: Step<"confirm"> & { booking: boolean }) {
  const text = CONFIRM[role];
  const [usePicture, setUsePicture] = useState(account.usePicture ?? true);
  // A tutor's picture is reviewed with the profile, so it is never taken over.
  const offered = role === "LEARNER" && !!account.person.picture;
  return (
    <div className="grid gap-4 text-center">
      <WhoIsIt person={account.person} />
      {offered && (
        <label className="mx-auto flex min-h-9 cursor-pointer items-center gap-2 text-left text-sm">
          <input type="checkbox" className="size-4 shrink-0 accent-primary" checked={usePicture} disabled={social.busy} onChange={(e) => setUsePicture(e.target.checked)} />
          <span>Dùng ảnh này làm ảnh đại diện. Gia sư thấy ảnh sau khi chốt kế hoạch.</span>
        </label>
      )}
      <div className="grid gap-1 text-sm">
        <p>{text.what}</p>
        <p className="text-muted-foreground">Loại tài khoản không đổi được sau khi tạo.</p>
      </div>
      <ErrorBox error={social.error} />
      <Button size="lg" disabled={social.busy} onClick={() => social.create(offered && usePicture)}>{social.busy ? "Đang tạo tài khoản…" : "Tạo tài khoản và tiếp tục"}</Button>
      <button type="button" className={`${textLink} text-sm`} disabled={social.busy} onClick={social.back}>Sử dụng tài khoản khác</button>
      {!(booking && role === "LEARNER") && <p className="border-t pt-4 text-sm">
        {text.ask} <button type="button" className={textLink} disabled={social.busy} onClick={() => social.choose(text.to)}>{text.other}</button>
      </p>}
    </div>
  );
}

function WhoIsIt({ person: { name, picture, email } }: { person: Person }) {
  const [broken, setBroken] = useState(false);
  if (!name && !email) return null;
  return (
    <div className="grid justify-items-center gap-1">
      {picture && !broken
        ? <img src={picture} alt="" referrerPolicy="no-referrer" className="size-16 rounded-full object-cover" onError={() => setBroken(true)} />
        : <span aria-hidden className="flex size-16 items-center justify-center rounded-full bg-accent text-xl font-bold text-primary">{name ? initials(name) : email![0].toUpperCase()}</span>}
      {name && <p className="mt-1 font-semibold text-heading">{name}</p>}
      {email && <p className="text-sm break-words text-muted-foreground">{email}</p>}
    </div>
  );
}

export function CodeStep({ step: { account, sentAt }, social }: Step<"code">) {
  const [code, setCode] = useState("");
  const wait = useResendWait(sentAt);
  return (
    <form className="grid gap-4" onSubmit={(e) => { e.preventDefault(); social.enterCode(code); }}>
      <p className="text-center text-sm">Nhập mã 6 số vừa gửi đến {account.person.email ? <strong className="break-words">{account.person.email}</strong> : "email Facebook của bạn"}.</p>
      <div className="grid gap-1.5">
        <Label htmlFor="facebook-code">Mã xác nhận</Label>
        <Input id="facebook-code" required inputMode="numeric" autoComplete="one-time-code" pattern="[0-9]{6}" title="Nhập đủ 6 chữ số" maxLength={6}
          value={code} onChange={(e) => setCode(e.target.value)} />
      </div>
      <ErrorBox error={social.error} />
      <Button type="submit" size="lg" disabled={social.busy}>{social.busy ? "Đang xác nhận…" : "Xác nhận và đăng nhập"}</Button>
      <Button type="button" variant="outline" disabled={social.busy || wait > 0} onClick={social.resend}>{wait > 0 ? `Gửi lại mã sau ${wait}s` : "Gửi lại mã"}</Button>
    </form>
  );
}

export function OtherRoleStep({ step: { account, wanted, role }, social, onContinue }: Step<"other-role"> & { onContinue: () => void }) {
  return (
    <div className="grid gap-4 text-center">
      <p className="text-sm">
        <strong className="break-words">{account.person.email ?? "Email này"}</strong> đang là tài khoản {ROLE_WORD[role]} trên Lumi.{" "}
        {wanted === "TUTOR" ? "Để dạy học" : "Để tìm gia sư và đặt lịch học"}, hãy đăng ký bằng một email khác.
      </p>
      <ErrorBox error={social.error} />
      <Button size="lg" className="h-auto min-h-10 whitespace-normal" disabled={social.busy} onClick={onContinue}>Tiếp tục với tài khoản {ROLE_WORD[role]}</Button>
      <button type="button" className={`${textLink} text-sm`} disabled={social.busy} onClick={() => void social.switchAccount()}>Sử dụng tài khoản khác</button>
    </div>
  );
}
