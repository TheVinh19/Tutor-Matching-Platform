"use client";
import { useState } from "react";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { ErrorBox, NativeSelect, StatusBadge, useAction } from "@/components/common";
import { EVIDENCE_LABEL, REVIEW_STATUS } from "@/config/labels";
import { useLoad } from "@/hooks/use-load";
import { api } from "@/lib/api";
import { useCatalog } from "@/features/tutors/catalog";
import { subjectKey } from "@/features/tutors/subject-groups";
import type { EvidenceKind, ProfileExtras, ReviewStatus, SubjectLevel, TutorProfile } from "@/types/api";

const NEW_VIDEO = { id: null as string | null, url: "", title: "", subject: "" };
const NEW_EVIDENCE = { id: null as number | null, kind: "DEGREE" as EvidenceKind, title: "", url: "", note: "", subjects: [] as string[] };
const fromKey = (k: string): SubjectLevel => {
  const [subjectCode, levelCode] = k.split("|");
  return { subjectCode, levelCode };
};

/** /tutor/profile, below the editor: the items an admin reviews one by one. Evidence can be edited once sent back; videos can also be replaced. */
export function ProfileExtrasPanel({ profile, extras: { data, error, reload } }: { profile: TutorProfile; extras: ReturnType<typeof useLoad<ProfileExtras>> }) {
  const { catalog, subjectLevel } = useCatalog();
  const [video, setVideo] = useState(NEW_VIDEO);
  const [evidence, setEvidence] = useState(NEW_EVIDENCE);
  const [subject, setSubject] = useState("");
  const [level, setLevel] = useState("");
  const act = useAction();
  const send = (path: string, id: string | number | null, body: unknown, reset: () => void) => act.run(async () => {
    await api(`/v1/tutors/me/${path}${id === null ? "" : `/${id}`}`, { method: id === null ? "POST" : "PUT", body }); reset(); await reload();
  });
  const liveVideos = data?.videos.filter((v) => v.status !== "REJECTED").length ?? 0;
  const subjects = data?.subjects ?? [];
  const canEditVideo = (status: ReviewStatus) => status === "APPROVED"
    || (status === "REJECTED" ? liveVideos < 3 : profile.status === "DRAFT" || profile.status === "REJECTED");
  const replacingApproved = data?.videos.some((v) => v.id === video.id && v.status === "APPROVED");

  return (
    <div className="mt-6 grid gap-4 lg:grid-cols-2">
      {(error ?? act.error) && <div className="lg:col-span-2"><ErrorBox error={error ?? act.error} /></div>}
      <Card>
        <CardHeader><CardTitle>Bằng cấp và kinh nghiệm theo môn</CardTitle></CardHeader>
        <CardContent className="grid content-start gap-3 text-sm">
          <p className="text-muted-foreground">
            Học sinh thấy tiêu đề minh chứng đã duyệt ngay cạnh môn. Lumi không công khai link giấy tờ; hãy đặt quyền xem trên Drive cho phù hợp.
            Muốn vào thẳng Hạng 2, mỗi môn cần đủ bằng cấp đúng chuyên ngành và kinh nghiệm dạy từ 1 năm.
          </p>
          <ul className="grid gap-2">
            {data?.evidence.map((e) => (
              <Item key={e.id} status={e.status} reason={e.rejectReason} onEdit={e.status !== "REJECTED" ? undefined : () => setEvidence({
                id: e.id, kind: e.kind, title: e.title, url: e.url, note: e.note ?? "",
                // Subjects dropped from the profile since then have no checkbox to untick.
                subjects: e.subjects.map(subjectKey).filter((k) => subjects.some((s) => subjectKey(s) === k)),
              })}>
                <span className="font-medium">{e.title || EVIDENCE_LABEL[e.kind]}</span>
                <span className="text-muted-foreground"> · {EVIDENCE_LABEL[e.kind]} · {e.subjects.map(subjectLevel).join(", ") || "chưa gắn môn"} · </span>
                <a href={e.url} target="_blank" rel="noreferrer" className="text-primary hover:underline">Xem giấy tờ</a>
              </Item>
            ))}
          </ul>
          <form className="grid gap-2 border-t pt-3" onSubmit={(e) => {
            e.preventDefault();
            void send("evidence", evidence.id, { kind: evidence.kind, title: evidence.title, url: evidence.url, note: evidence.note || null, subjects: evidence.subjects.map(fromKey) },
              () => setEvidence(NEW_EVIDENCE));
          }}>
            <p className="font-medium">{evidence.id === null ? "Thêm minh chứng" : "Sửa minh chứng"}</p>
            <div className="flex flex-wrap gap-1.5" role="group" aria-label="Loại minh chứng">
              {(Object.keys(EVIDENCE_LABEL) as EvidenceKind[]).map((k) => (
                <Button key={k} type="button" size="sm" variant={k === evidence.kind ? "default" : "outline"} aria-pressed={k === evidence.kind}
                  onClick={() => setEvidence({ ...evidence, kind: k })}>{EVIDENCE_LABEL[k]}</Button>
              ))}
            </div>
            <Input aria-label="Tiêu đề minh chứng" required maxLength={150} value={evidence.title} onChange={(e) => setEvidence({ ...evidence, title: e.target.value })}
              placeholder={evidence.kind === "DEGREE" ? "Ví dụ: Cử nhân Sư phạm Toán" : "Ví dụ: 1 năm dạy Toán THCS"} />
            <Input type="url" aria-label="Link giấy tờ" required maxLength={500} placeholder="https://drive.google.com/..."
              value={evidence.url} onChange={(e) => setEvidence({ ...evidence, url: e.target.value })} />
            <Input aria-label="Ghi chú cho admin" maxLength={1000} placeholder="Ghi chú cho admin (tùy chọn)"
              value={evidence.note} onChange={(e) => setEvidence({ ...evidence, note: e.target.value })} />
            <fieldset>
              <legend className="mb-1 font-medium">Chứng minh cho môn nào?</legend>
              {subjects.length === 0 && <p className="text-muted-foreground">Chọn môn và lưu nháp hồ sơ trước.</p>}
              <div className="flex flex-wrap gap-x-4 gap-y-1.5">
                {subjects.map(subjectKey).map((k) => (
                  <label key={k} className="flex items-center gap-2">
                    <input type="checkbox" className="size-4 accent-primary" checked={evidence.subjects.includes(k)}
                      onChange={() => setEvidence({ ...evidence, subjects: evidence.subjects.includes(k) ? evidence.subjects.filter((x) => x !== k) : [...evidence.subjects, k] })} />
                    {subjectLevel(fromKey(k))}
                  </label>
                ))}
              </div>
            </fieldset>
            <div className="flex gap-2">
              <Button type="submit" disabled={act.pending || evidence.subjects.length === 0}>{evidence.id === null ? "Gửi duyệt" : "Gửi lại"}</Button>
              {evidence.id !== null && <Button type="button" variant="ghost" onClick={() => setEvidence(NEW_EVIDENCE)}>Hủy</Button>}
            </div>
          </form>
        </CardContent>
      </Card>

      <div className="grid content-start gap-4">
        <Card>
          <CardHeader><CardTitle>Video dạy minh họa</CardTitle></CardHeader>
          <CardContent className="grid gap-3 text-sm">
            <p className="text-muted-foreground">Dán link YouTube, tối đa 3 video. Hồ sơ chỉ hiện công khai khi có ít nhất 1 video được duyệt cho môn đã duyệt.</p>
            <ul className="grid gap-2">
              {data?.videos.map((v) => (
                <Item key={v.id} status={v.status} reason={v.rejectReason} editLabel="Thay video" onEdit={canEditVideo(v.status) ? () => setVideo({
                  id: v.id, url: v.url, title: v.title ?? "",
                  subject: v.subjectCode && v.levelCode ? subjectKey({ subjectCode: v.subjectCode, levelCode: v.levelCode }) : "",
                }) : undefined}>
                  <a href={v.url} target="_blank" rel="noreferrer" className="break-all text-primary hover:underline">{v.title ?? v.url}</a>
                  {v.subjectCode && v.levelCode && <span className="text-muted-foreground"> · {subjectLevel({ subjectCode: v.subjectCode, levelCode: v.levelCode })}</span>}
                </Item>
              ))}
            </ul>
            {(liveVideos < 3 || video.id !== null) && (
              <form className="grid gap-2 border-t pt-3" onSubmit={(e) => {
                e.preventDefault(); void send("videos", video.id, { url: video.url, title: video.title, ...fromKey(video.subject) }, () => setVideo(NEW_VIDEO));
              }}>
                <p className="font-medium">{video.id === null ? "Thêm video" : "Thay video"}</p>
                {replacingApproved && (
                  <p className="rounded-lg bg-accent p-3">Video đang hiện sẽ ẩn ngay và bản mới phải chờ duyệt. Nếu đây là video duy nhất, hồ sơ tạm không xuất hiện công khai.</p>
                )}
                <Input type="url" aria-label="Link YouTube" required placeholder="https://www.youtube.com/watch?v=..." value={video.url} onChange={(e) => setVideo({ ...video, url: e.target.value })} />
                <Input aria-label="Tên bài" required maxLength={150} placeholder="Ví dụ: Giải phương trình bậc nhất, Toán 8" value={video.title} onChange={(e) => setVideo({ ...video, title: e.target.value })} />
                <NativeSelect aria-label="Môn và cấp của video" required value={video.subject} onChange={(e) => setVideo({ ...video, subject: e.target.value })}>
                  <option value="">{subjects.length ? "Môn và cấp…" : "Chọn môn và lưu nháp hồ sơ trước"}</option>
                  {subjects.map(subjectKey).map((k) => <option key={k} value={k}>{subjectLevel(fromKey(k))}</option>)}
                </NativeSelect>
                <div className="flex gap-2">
                  <Button type="submit" disabled={act.pending}>{video.id === null ? "Gửi duyệt" : "Gửi lại"}</Button>
                  {video.id !== null && <Button type="button" variant="ghost" onClick={() => setVideo(NEW_VIDEO)}>Hủy</Button>}
                </div>
              </form>
            )}
          </CardContent>
        </Card>

        <Card>
          <CardHeader><CardTitle>Kết quả duyệt từng môn</CardTitle></CardHeader>
          <CardContent className="grid gap-3 text-sm">
            <ul className="grid gap-2">
              {subjects.map((s) => <Item key={subjectKey(s)} status={s.status} reason={s.rejectReason}>{subjectLevel(s)}</Item>)}
            </ul>
            {profile.status === "APPROVED" && (
              <>
                <p className="text-muted-foreground">
                  Thêm môn mới, hoặc gửi lại môn cần sửa sau khi bổ sung minh chứng. Môn chưa dùng cho tìm kiếm và đặt lịch đến khi được duyệt.
                </p>
                <form className="flex flex-wrap gap-2" onSubmit={(e) => {
                  e.preventDefault(); void send("subjects", null, { subjectCode: subject, levelCode: level }, () => { setSubject(""); setLevel(""); });
                }}>
                  <NativeSelect aria-label="Môn" required className="w-40" value={subject} onChange={(e) => setSubject(e.target.value)}>
                    <option value="">Môn…</option>{catalog?.subjects.map((s) => <option key={s.code} value={s.code}>{s.name}</option>)}
                  </NativeSelect>
                  <NativeSelect aria-label="Cấp học" required className="w-40" value={level} onChange={(e) => setLevel(e.target.value)}>
                    <option value="">Cấp…</option>{catalog?.levels.map((l) => <option key={l.code} value={l.code}>{l.name}</option>)}
                  </NativeSelect>
                  <Button type="submit" disabled={act.pending}>Gửi duyệt</Button>
                </form>
              </>
            )}
          </CardContent>
        </Card>
      </div>
    </div>
  );
}

/** One reviewed item: what it is, its decision, and the reason when it was sent back. */
function Item({ status, reason, editLabel = "Sửa mục này", onEdit, children }: {
  status: ReviewStatus; reason: string | null; editLabel?: string; onEdit?: () => void; children: React.ReactNode;
}) {
  const edit = onEdit && <Button type="button" size="sm" variant="outline" className="w-fit" onClick={onEdit}>{editLabel}</Button>;
  return (
    <li className="grid gap-1">
      <div className="flex items-start justify-between gap-2">
        <span className="min-w-0">{children}</span>
        <StatusBadge value={REVIEW_STATUS[status]} />
      </div>
      {status === "REJECTED" && (
        <div className="flex flex-wrap items-center gap-2 rounded-lg border border-destructive/30 bg-destructive/5 px-3 py-2">
          <span className="min-w-0 flex-1">{reason}</span>
          {edit}
        </div>
      )}
      {status !== "REJECTED" && edit}
    </li>
  );
}
