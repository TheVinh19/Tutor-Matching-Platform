"use client";
import { useEffect, useState } from "react";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { Textarea } from "@/components/ui/textarea";
import { Empty, ErrorBox, Loading, NativeSelect, PageTitle, StatusBadge, useAction } from "@/components/common";
import { fmtRate, FRAUD_STATUS, RANK_FLAG } from "@/config/labels";
import { ConfirmModal } from "@/components/confirm-modal";
import { useLoad } from "@/hooks/use-load";
import { useUrlState } from "@/hooks/use-url-state";
import { isUuid } from "@/lib/url-state";
import { cn } from "@/lib/utils";
import { api } from "@/lib/api";
import { ExpIntegrity } from "@/features/admin/exp-integrity";
import { RiskCancel } from "@/features/admin/risk-cancel";
import { TutorBlock } from "@/features/admin/tutor-block";
import { DecisionList, ExpLedgerList, RankSummary } from "@/features/reputation/rank-panel";
import type { RankDetail, RankFlag, RankView } from "@/types/api";

/** /admin/ranks?co=&gia-su=: the system flags, the admin decides with a reason (P09/P10: decide within 2 working days, never automatic). */
export function RankReview() {
  const [flag, setFlag] = useUrlState<RankFlag | "">("co", "", (v) => Object.hasOwn(RANK_FLAG, v));
  const [selected, setSelected] = useUrlState<string>("gia-su", "", isUuid, true);
  const { data, error, reload } = useLoad<RankView[]>(`/v1/tutors/admin/ranks${flag ? `?flag=${flag}` : ""}`);
  const sync = useAction();
  return (
    <>
      <PageTitle title="Xét Hạng gia sư" description="Cờ do hệ thống tính từ EXP, tỷ lệ hoàn thành, số người thuê, gia hạn và kỷ luật. Hạng chỉ đổi khi admin quyết định.">
        <div className="flex flex-wrap gap-2">
          <NativeSelect aria-label="Lọc cờ" className="w-52" value={flag} onChange={(e) => setFlag(e.target.value as RankFlag | "")}>
            <option value="">Tất cả</option>
            {(Object.keys(RANK_FLAG) as RankFlag[]).map((f) => <option key={f} value={f}>{RANK_FLAG[f][0]}</option>)}
          </NativeSelect>
          <Button variant="outline" disabled={sync.pending} onClick={() => sync.run(async () => { await api("/v1/tutors/admin/ranks/sync", { method: "POST" }); await reload(); })}>
            {sync.pending ? "Đang đồng bộ…" : "Đồng bộ số liệu"}
          </Button>
        </div>
      </PageTitle>
      <ErrorBox error={error} onRetry={reload} />
      <ErrorBox error={sync.error} />
      <div className="grid grid-cols-[minmax(0,1fr)] gap-4 lg:grid-cols-[minmax(0,1fr)_minmax(0,1.2fr)]">
        <Card className={cn("self-start", selected && "max-lg:hidden")}>
          <CardContent className="pt-6">
            {error && !data ? null : !data ? <Loading className="h-40" /> : data.length === 0 ? <Empty>Không có gia sư nào.</Empty> : (
              <ul className="grid gap-1.5">
                {data.map((v) => (
                  <li key={v.accountId}>
                    <button type="button" aria-pressed={selected === v.accountId} onClick={() => setSelected(v.accountId)}
                      className={`grid w-full gap-1 rounded-md border p-2 text-left text-sm hover:bg-accent ${selected === v.accountId ? "border-primary" : ""}`}>
                      <span className="flex items-center justify-between gap-2 font-medium">{v.fullName} <StatusBadge value={v.verifying ? FRAUD_STATUS.REVIEWING : RANK_FLAG[v.flag]} /></span>
                      <span className="text-xs text-muted-foreground">Hạng {v.rank} · {v.exp.toLocaleString("vi-VN")} EXP · {fmtRate(v.completionRate)}</span>
                    </button>
                  </li>
                ))}
              </ul>
            )}
          </CardContent>
        </Card>
        {selected ? (
          <div className="grid content-start gap-4">
            <Button size="sm" variant="outline" className="w-fit lg:hidden" onClick={() => setSelected("")}>← Danh sách</Button>
            <RankDetailPanel key={selected} id={selected} onChange={reload} />
          </div>
        ) : <Empty>Chọn một gia sư để xem chi tiết.</Empty>}
      </div>
    </>
  );
}

function RankDetailPanel({ id, onChange }: { id: string; onChange: () => void }) {
  const loaded = useLoad<RankDetail>(`/v1/tutors/admin/ranks/${id}`);
  const { error, reload } = loaded;
  const [saved, setSaved] = useState<RankDetail | null>(null); // the answer to the last decision or penalty, until something newer is loaded
  useEffect(() => setSaved(null), [loaded.data]);
  const data = saved ?? loaded.data;
  const [rank, setRank] = useState(0);
  const [reason, setReason] = useState("");
  const [points, setPoints] = useState(30);
  const [refType, setRefType] = useState<"SESSION" | "PLAN">("SESSION");
  const [refId, setRefId] = useState("");
  const [penaltyReason, setPenaltyReason] = useState("");
  const decide = useAction();
  const penalize = useAction();
  const [asking, setAsking] = useState<"RANK" | "PENALTY" | null>(null);
  if (error && !data) return <ErrorBox error={error} onRetry={reload} />;
  if (!data) return <Loading className="h-64" />;
  const v = data.view;
  // Promotion is one step only; preselect the flagged direction, otherwise the admin picks.
  const options = [1, 2, 3].filter((r) => r < v.rank || r === v.rank + 1);
  const target = rank || (v.flag === "ELIGIBLE_UP" ? v.rank + 1 : v.flag === "MUST_REVIEW" ? v.rank - 1 : 0);
  const done = (now: RankDetail) => { setSaved(now); setAsking(null); onChange(); };
  const again = async () => { await reload(); onChange(); };

  return (
    <div className="grid content-start gap-4">
      {error && <div className="grid gap-1"><p className="text-sm text-warning">Chưa tải lại được, số liệu dưới đây có thể đã cũ.</p><ErrorBox error={error} onRetry={again} /></div>}
      <RankSummary view={v} />
      <Card>
        <CardHeader><CardTitle>Quyết định Hạng</CardTitle></CardHeader>
        <CardContent>
          <form className="grid gap-2" onSubmit={(e) => {
            e.preventDefault();
            setAsking("RANK");
          }}>
            <div className="flex gap-1.5" role="group" aria-label="Hạng mới">
              {options.map((r) => (
                <Button key={r} type="button" size="sm" variant={r === target ? "default" : "outline"} aria-pressed={r === target} onClick={() => setRank(r)}>
                  {r > v.rank ? "Lên" : "Hạ"} Hạng {r}
                </Button>
              ))}
            </div>
            <Textarea aria-label="Căn cứ quyết định" required maxLength={1000} placeholder="Căn cứ: điều kiện đã kiểm tra, minh chứng, log học…" value={reason} onChange={(e) => setReason(e.target.value)} />
            <Button type="submit" size="sm" className="w-fit" disabled={decide.pending || !target || !reason.trim()}>Lưu quyết định</Button>
            <p className="text-xs text-muted-foreground">Lên Hạng chỉ khi hệ thống báo đủ điều kiện và lên từng bậc. Hạ Hạng về mức cao nhất còn đáp ứng.</p>
          </form>
          <ConfirmModal title={`${target > v.rank ? "Lên" : "Hạ"} Hạng cho ${v.fullName}`} action="Lưu quyết định" open={asking === "RANK"} pending={decide.pending} error={decide.error} onClose={() => setAsking(null)}
            onConfirm={() => void decide.run(async () => {
              done(await api<RankDetail>(`/v1/tutors/admin/ranks/${id}/decide`, { method: "POST", body: { rank: target, reason } }));
              setReason(""); setRank(0);
            })}>
            <p>Hạng {v.rank} thành <b>Hạng {target}</b>, có hiệu lực ngay và hiện trên hồ sơ công khai.</p>
            <p>Học phí theo Hạng mới áp dụng cho đề xuất lịch gửi từ lúc này. Các kỳ đã đề xuất hoặc đã thanh toán giữ nguyên giá.</p>
            <p className="wrap-anywhere"><span className="font-medium">Căn cứ:</span> {reason}</p>
          </ConfirmModal>
        </CardContent>
      </Card>
      <Card>
        <CardHeader><CardTitle>Phạt EXP sau xác minh</CardTitle></CardHeader>
        <CardContent>
          <form className="grid gap-2" onSubmit={(e) => {
            e.preventDefault();
            setAsking("PENALTY");
          }}>
            <div className="flex flex-wrap gap-1.5" role="group" aria-label="Mức phạt">
              {[[30, "Muộn/thiếu giờ −30"], [100, "Tự ý bỏ buổi −100"], [200, "Phá cam kết giữa kỳ −200"]].map(([p, label]) => (
                <Button key={p} type="button" size="sm" variant={p === points ? "default" : "outline"} aria-pressed={p === points}
                  onClick={() => { setPoints(p as number); setRefType(p === 200 ? "PLAN" : "SESSION"); }}>{label}</Button>
              ))}
            </div>
            <div className="grid gap-1.5">
              <Label htmlFor="pen-ref">Mã {refType === "PLAN" ? "kỳ học" : "buổi học"}</Label>
              <Input id="pen-ref" required pattern="[0-9a-fA-F-]{36}" title="UUID của buổi/kỳ" value={refId} onChange={(e) => setRefId(e.target.value.trim())} />
            </div>
            <Textarea aria-label="Kết luận xác minh" required maxLength={1000} placeholder="Kết luận xác minh vi phạm" value={penaltyReason} onChange={(e) => setPenaltyReason(e.target.value)} />
            <Button type="submit" size="sm" variant="destructive" className="w-fit" disabled={penalize.pending || !penaltyReason.trim() || !refId}>Ghi phạt</Button>
            <p className="text-xs text-muted-foreground">Mỗi buổi/kỳ chỉ một mức phạt. Phạt không tự hạ Hạng.</p>
          </form>
          <ConfirmModal title={`Phạt EXP của ${v.fullName}`} action={`Trừ ${points} EXP`} variant="destructive" open={asking === "PENALTY"} pending={penalize.pending} error={penalize.error} onClose={() => setAsking(null)}
            onConfirm={() => void penalize.run(async () => {
              done(await api<RankDetail>(`/v1/tutors/admin/ranks/${id}/penalties`, { method: "POST", body: { points, reason: penaltyReason, refType, refId } }));
              setPenaltyReason(""); setRefId("");
            })}>
            <p>Trừ <b>{points} EXP</b>: {v.exp.toLocaleString("vi-VN")} còn khoảng {Math.max(0, v.exp - points).toLocaleString("vi-VN")} EXP. Gia sư thấy khoản trừ và lý do trong sổ EXP.</p>
            <p>Mỗi {refType === "PLAN" ? "kỳ học" : "buổi học"} chỉ ghi được một mức phạt. Hạng và thu nhập không đổi.</p>
            <p className="wrap-anywhere"><span className="font-medium">Kết luận:</span> {penaltyReason}</p>
          </ConfirmModal>
        </CardContent>
      </Card>
      <ExpIntegrity tutorId={id} onChange={again} />
      <TutorBlock tutorId={id} />
      <RiskCancel tutorId={id} />
      <DecisionList decisions={data.decisions} />
      <ExpLedgerList entries={data.entries} />
    </div>
  );
}
