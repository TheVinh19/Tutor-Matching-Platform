"use client";
import { useState } from "react";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { ErrorBox, Skeleton, useAction } from "@/components/common";
import { Modal } from "@/components/modal";
import { useLoad } from "@/hooks/use-load";
import { api, ApiError, fmtDateTime } from "@/lib/api";
import type { AiConsent, AiStatus } from "@/types/api";

const PATH = "/v1/ai/consent";
const KINDS = { ADULT: "Tôi từ 18 tuổi trở lên", GUARDIAN: "Tôi là cha mẹ hoặc người giám hộ và đồng ý cho con dùng" } as const;
type Kind = keyof typeof KINDS;

/** What AI the signed-in person may use today. */
export const useAiStatus = () => useLoad<AiStatus>("/v1/ai/status");

/** The AI terms, shown before the first use of a real provider that is open to everyone. A tutor agrees only for themselves. */
export function AiConsentDialog({ role, open, onClose, onAgreed }: { role: "LEARNER" | "TUTOR"; open: boolean; onClose: () => void; onAgreed: () => void }) {
  return <Modal title="Điều khoản dùng AI" open={open} onClose={onClose}><Terms role={role} onAgreed={onAgreed} onClose={onClose} /></Modal>;
}

function Terms({ role, onAgreed, onClose }: { role: "LEARNER" | "TUTOR"; onAgreed: () => void; onClose: () => void }) {
  const { data, error, reload } = useLoad<AiConsent>(PATH);
  const [kind, setKind] = useState<Kind | null>(null);
  const act = useAction();
  const kinds: Kind[] = role === "LEARNER" ? ["ADULT", "GUARDIAN"] : ["ADULT"];
  return (
    <form className="grid gap-4 text-sm" onSubmit={(e) => {
      e.preventDefault();
      void act.run(async () => {
        try {
          await api(PATH, { method: "PUT", body: { kind, textVersion: data?.textVersion } });
        } catch (e) {
          if (e instanceof ApiError && e.code === "CONSENT_TEXT_CHANGED") {
            setKind(null);
            await reload();
          }
          throw e;
        }
        onAgreed();
      });
    }}>
      <ErrorBox error={error} onRetry={() => void reload()} />
      {!data && !error && <div role="status"><span className="sr-only">Đang tải</span><Skeleton className="h-32" /></div>}
      {data && (
        <>
          <ul className="grid list-disc gap-2 pl-5">{data.text.map((line) => <li key={line}>{line}</li>)}</ul>
          <fieldset className="grid gap-2">
            <legend className="mb-2 font-medium text-heading">Bạn xác nhận</legend>
            {kinds.map((k) => (
              <label key={k} className="flex cursor-pointer items-start gap-2.5 rounded-lg border p-3 has-checked:border-primary has-checked:bg-accent">
                <input type="radio" name="ai-consent" required className="mt-0.5 size-4 shrink-0 accent-primary" checked={kind === k} onChange={() => setKind(k)} />
                {KINDS[k]}
              </label>
            ))}
          </fieldset>
          <ErrorBox error={act.error} />
          <div className="flex flex-wrap gap-2">
            <Button type="submit" disabled={act.pending || !kind}>{act.pending ? "Đang lưu…" : "Đồng ý"}</Button>
            <Button type="button" variant="outline" onClick={onClose}>Để sau</Button>
          </div>
        </>
      )}
    </form>
  );
}

/** On the profile page: agree to the AI terms or take that back. Nothing to show while everyone gets the mock provider. */
export function AiConsentCard({ role }: { role: "LEARNER" | "TUTOR" }) {
  const status = useAiStatus();
  const consent = useLoad<AiConsent>(PATH);
  const [open, setOpen] = useState(false);
  const act = useAction();
  const reload = async () => { await Promise.all([status.reload(), consent.reload()]); };
  if (!status.data?.consentRequired && !consent.data?.kind) return null;
  return (
    <Card>
      <CardHeader><CardTitle>Điều khoản AI</CardTitle></CardHeader>
      <CardContent className="grid gap-3">
        {consent.data?.kind
          ? <p>{KINDS[consent.data.kind]}. Đã đồng ý lúc {fmtDateTime(consent.data.agreedAt)}.</p>
          : <p>Các chức năng AI cần bạn đọc và đồng ý điều khoản. Phần còn lại của Lumi vẫn dùng bình thường.</p>}
        <ErrorBox error={act.error} />
        {consent.data?.kind
          ? <Button size="sm" variant="outline" className="w-fit" disabled={act.pending} onClick={() => void act.run(async () => { await api(PATH, { method: "DELETE" }); await reload(); })}>Rút lại đồng ý</Button>
          : <Button size="sm" className="w-fit" onClick={() => setOpen(true)}>Đọc điều khoản</Button>}
        <AiConsentDialog role={role} open={open} onClose={() => setOpen(false)} onAgreed={() => { setOpen(false); void reload(); }} />
      </CardContent>
    </Card>
  );
}
