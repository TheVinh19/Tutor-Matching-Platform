import Link from "next/link";
import { buttonVariants } from "@/components/ui/button";
import { Badge } from "@/components/ui/badge";
import { ProfilePanel, ProfileSection } from "@/components/profile-section";
import type { Me } from "@/types/api";

/** How the account is signed in to. The phone and the birth date are at the top of the profile. */
export function AccountInfo({ me }: { me: Me }) {
  return (
    <ProfilePanel>
      <ProfileSection title="Đăng nhập">
        <ul className="divide-y">
          <Row title={me.email ?? "Chưa có email"} text="Email đăng nhập, chưa đổi được">
            {me.email && (me.emailVerified ? <Badge variant="success">Đã xác minh</Badge> : <Badge variant="warning">Chưa xác minh</Badge>)}
          </Row>
          <Row title="Mật khẩu" text="Lumi gửi mã về email để đặt mật khẩu mới">
            <Link href="/forgot-password" className={buttonVariants({ variant: "outline" })}>Đổi mật khẩu</Link>
          </Row>
          <Row title="Facebook" text={me.facebookLinked ? "Đăng nhập được bằng Facebook" : "Liên kết khi bạn đăng nhập bằng Facebook lần đầu"}>
            {me.facebookLinked ? <Badge variant="success">Đã liên kết</Badge> : <Badge variant="outline">Chưa liên kết</Badge>}
          </Row>
          <Row title="Google" text="Dùng được khi email Google trùng email đăng nhập ở trên" />
        </ul>
      </ProfileSection>
    </ProfilePanel>
  );
}

function Row({ title, text, children }: { title: string; text: string; children?: React.ReactNode }) {
  return (
    <li className="flex flex-wrap items-center justify-between gap-3 py-3 first:pt-0 last:pb-0">
      <span className="min-w-0"><span className="block font-medium wrap-anywhere">{title}</span><span className="text-[13px] text-muted-foreground">{text}</span></span>
      {children}
    </li>
  );
}
