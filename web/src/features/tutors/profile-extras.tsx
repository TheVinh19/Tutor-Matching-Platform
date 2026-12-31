"use client";
import { useState } from "react";
import { ExternalLink, Plus } from "lucide-react";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { ErrorBox, Field, NativeSelect, StatusBadge, useAction } from "@/components/common";
import { EVIDENCE_LABEL, REVIEW_STATUS } from "@/config/labels";
import { api } from "@/lib/api";
import type { useCatalog } from "@/features/tutors/catalog";
import { isLocked } from "@/features/tutors/profile-steps";
import { groupSubjects, subjectKey } from "@/features/tutors/subject-groups";
import type { EvidenceKind, ProfileExtras, ProfileStatus, ReviewStatus, SubjectLevel, TutorEvidence, TutorVideo } from "@/types/api";

const MAX_VIDEOS = 3;
type Names = ReturnType<typeof useCatalog>;
/** Which add/edit forms are open ("evidence:new", "video:<id>"). Each form keeps its own text, so several can be open at once. */
export type OpenForms = { open: string[]; toggle: (key: string) => void };

const fromKey = (k: string): SubjectLevel => {
  const [subjectCode, levelCode] = k.split("|");
  return { subjectCode, levelCode };
};
const send = (path: string, id: string | number | undefined, body: unknown) =>
  api(`/v1/tutors/me/${path}${id === undefined ? "" : `/${id}`}`, { method: id === undefined ? "POST" : "PUT", body });

/** Evidence, reviewed one by one. An item can be edited only once the admin sent it back. */
export function EvidenceSection({ extras, names, forms, reload }: { extras: ProfileExtras; names: Names; forms: OpenForms; reload: () => Promise<void> }) {
  const subjectCodes = [...new Set(extras.subjects.map((s) => s.subjectCode))];
  return (
    <Card>
      <CardHeader><CardTitle>Bằng cấp và kinh nghiệm <span className="text-sm font-normal text-muted-foreground">(tùy chọn)</span></CardTitle></CardHeader>
      <CardContent className="grid gap-3 text-sm">
        <p className="text-muted-foreground">
          Học sinh thấy tiêu đề minh chứng đã duyệt ngay cạnh môn. Lumi không công khai link giấy tờ; hãy đặt quyền xem trên Drive cho phù hợp.
          Muốn vào thẳng Hạng 2, mỗi môn cần đủ bằng cấp đúng chuyên ngành và kinh nghiệm dạy từ 1 năm.
        </p>
        {extras.evidence.length > 0 && (
          <ul>
            {extras.evidence.map((e) => {
              const key = `evidence:${e.id}`;
              const open = forms.open.includes(key);
              return (
                <Item key={e.id} status={e.status} reason={e.rejectReason}
                  actions={e.status === "REJECTED" && !open && <Button type="button" size="sm" variant="outline" onClick={() => forms.toggle(key)}>Sửa minh chứng</Button>}
                  form={e.status === "REJECTED" && open && <EvidenceForm evidence={e} subjectCodes={subjectCodes} names={names} onClose={() => forms.toggle(key)} reload={reload} />}>
                  <p className="font-medium">{e.title || EVIDENCE_LABEL[e.kind]}</p>
                  <p className="text-muted-foreground">Môn: {e.subjectCodes.map(names.subject).join(", ") || "chưa gắn môn"} · {EVIDENCE_LABEL[e.kind]}</p>
                  <DocLink href={e.url}>Xem giấy tờ</DocLink>
                </Item>
              );
            })}
          </ul>
        )}
        {forms.open.includes("evidence:new")
          ? <EvidenceForm subjectCodes={subjectCodes} names={names} onClose={() => forms.toggle("evidence:new")} reload={reload} />
          : <Button type="button" variant="outline" className="w-fit" onClick={() => forms.toggle("evidence:new")}><Plus aria-hidden /> Thêm minh chứng</Button>}
      </CardContent>
    </Card>
  );
}

function EvidenceForm({ evidence, subjectCodes, names, onClose, reload }: {
  evidence?: TutorEvidence; subjectCodes: string[]; names: Names; onClose: () => void; reload: () => Promise<void>;
}) {
  const [f, setF] = useState({
    kind: evidence?.kind ?? ("DEGREE" as EvidenceKind), title: evidence?.title ?? "", url: evidence?.url ?? "", note: evidence?.note ?? "", subjects: evidence?.subjectCodes ?? [],
  });
  const { pending, error, run } = useAction();
  // Subjects dropped from the profile since then have no checkbox to untick.
  const chosen = f.subjects.filter((c) => subjectCodes.includes(c));
  return (
    <form className="grid gap-4 rounded-lg border bg-muted/50 p-4" onSubmit={async (e) => {
      e.preventDefault();
      if (await run(() => send("evidence", evidence?.id, { kind: f.kind, title: f.title, url: f.url, note: f.note || null, subjectCodes: chosen }))) {
        onClose();
        await reload();
      }
    }}>
      <p className="font-medium text-heading">{evidence ? "Sửa minh chứng" : "Minh chứng mới"}</p>
      <div role="group" aria-label="Loại minh chứng" className="grid gap-1.5">
        <span className="font-medium">Loại minh chứng <span aria-hidden className="text-destructive">*</span></span>
        <div className="flex flex-wrap gap-1.5">
          {(Object.keys(EVIDENCE_LABEL) as EvidenceKind[]).map((k) => (
            <Button key={k} type="button" size="sm" variant="outline" aria-pressed={k === f.kind} className={k === f.kind ? "border-primary bg-accent text-primary" : undefined}
              onClick={() => setF({ ...f, kind: k })}>{EVIDENCE_LABEL[k]}</Button>
          ))}
        </div>
      </div>
      <fieldset>
        <legend className="mb-1.5 font-medium">Chứng minh cho môn nào? <span aria-hidden className="text-destructive">*</span></legend>
        <div className="flex flex-wrap gap-x-4 gap-y-1.5">
          {subjectCodes.map((c) => (
            <label key={c} className="flex items-center gap-2">
              <input type="checkbox" className="size-4 accent-primary" checked={chosen.includes(c)}
                onChange={() => setF({ ...f, subjects: chosen.includes(c) ? chosen.filter((x) => x !== c) : [...chosen, c] })} />
              {names.subject(c)}
            </label>
          ))}
        </div>
        <p className="mt-1.5 text-xs text-muted-foreground">Một giấy tờ dùng được cho nhiều môn: chọn hết các môn đó.</p>
      </fieldset>
      <Field label="Tiêu đề minh chứng" hint={f.kind === "DEGREE" ? "Ví dụ: Cử nhân Sư phạm Toán" : "Ví dụ: 1 năm dạy Toán THCS"}>
        <Input required maxLength={150} value={f.title} onChange={(e) => setF({ ...f, title: e.target.value })} />
      </Field>
      <Field label="Link giấy tờ" hint="Link https, ví dụ https://drive.google.com/...">
        <Input type="url" required maxLength={500} pattern="https://.*" title="Link bắt đầu bằng https://" value={f.url} onChange={(e) => setF({ ...f, url: e.target.value })} />
      </Field>
      <Field label="Ghi chú cho admin" optional>
        <Input maxLength={1000} value={f.note} onChange={(e) => setF({ ...f, note: e.target.value })} />
      </Field>
      <ErrorBox error={error} />
      <div className="flex flex-wrap items-center gap-2">
        <Button type="submit" disabled={pending || chosen.length === 0}>{pending ? "Đang gửi…" : evidence ? "Gửi lại minh chứng" : "Gửi minh chứng để duyệt"}</Button>
        <Button type="button" variant="ghost" disabled={pending} onClick={onClose}>Hủy</Button>
        {chosen.length === 0 && <span className="text-xs text-muted-foreground">Chọn ít nhất một môn.</span>}
      </div>
    </form>
  );
}

/** Videos, at most three that were not sent back. Approved ones can be replaced; ones an admin may be looking at cannot change. */
export function VideoSection({ extras, status, dropped, names, forms, reload }: {
  extras: ProfileExtras; status?: ProfileStatus;
  /** Videos about a subject the tutor no longer teaches. */
  dropped: TutorVideo[];
  names: Names; forms: OpenForms; reload: () => Promise<void>;
}) {
  const live = extras.videos.filter((v) => v.status !== "REJECTED").length;
  const canEdit = (v: TutorVideo) => v.status === "APPROVED" || (v.status === "REJECTED" ? live < MAX_VIDEOS : !isLocked(status));
  return (
    <Card>
      <CardHeader><CardTitle>Video dạy minh họa <span className="text-sm font-normal text-muted-foreground">(tùy chọn khi gửi hồ sơ)</span></CardTitle></CardHeader>
      <CardContent className="grid gap-3 text-sm">
        <p className="text-muted-foreground">Dán link YouTube, tối đa {MAX_VIDEOS} video. Hồ sơ chỉ hiện công khai khi có ít nhất 1 video được duyệt cho môn đã duyệt.</p>
        {extras.videos.length > 0 && (
          <ul>
            {extras.videos.map((v) => {
              const key = `video:${v.id}`;
              const open = forms.open.includes(key);
              const editLabel = v.status === "REJECTED" ? "Sửa video" : "Thay video";
              return (
                <Item key={v.id} status={v.status} reason={v.rejectReason}
                  actions={canEdit(v) && !open && <Button type="button" size="sm" variant="outline" onClick={() => forms.toggle(key)}>{editLabel}</Button>}
                  form={canEdit(v) && open && <VideoForm video={v} subjects={extras.subjects} names={names} onClose={() => forms.toggle(key)} reload={reload} />}>
                  <p className="font-medium break-words">{v.title ?? v.url}</p>
                  <p className="text-muted-foreground">Môn: {v.subjectCode && v.levelCode ? names.subjectLevel({ subjectCode: v.subjectCode, levelCode: v.levelCode }) : "chưa gắn môn"}</p>
                  {dropped.includes(v) && <p className="text-destructive">Môn này không còn trong hồ sơ nên học sinh sẽ không thấy video. Bấm “{editLabel}” để chọn môn khác.</p>}
                  <DocLink href={v.url}>Xem video</DocLink>
                </Item>
              );
            })}
          </ul>
        )}
        {forms.open.includes("video:new")
          ? <VideoForm subjects={extras.subjects} names={names} onClose={() => forms.toggle("video:new")} reload={reload} />
          : live < MAX_VIDEOS
            ? <Button type="button" variant="outline" className="w-fit" onClick={() => forms.toggle("video:new")}><Plus aria-hidden /> Thêm video</Button>
            : <p className="text-muted-foreground">Đã đủ {MAX_VIDEOS} video.</p>}
      </CardContent>
    </Card>
  );
}

function VideoForm({ video, subjects, names, onClose, reload }: {
  video?: TutorVideo; subjects: SubjectLevel[]; names: Names; onClose: () => void; reload: () => Promise<void>;
}) {
  const [f, setF] = useState({
    url: video?.url ?? "", title: video?.title ?? "",
    subject: video?.subjectCode && video.levelCode ? subjectKey({ subjectCode: video.subjectCode, levelCode: video.levelCode }) : "",
  });
  const { pending, error, run } = useAction();
  const keys = subjects.map(subjectKey);
  return (
    <form className="grid gap-4 rounded-lg border bg-muted/50 p-4" onSubmit={async (e) => {
      e.preventDefault();
      if (await run(() => send("videos", video?.id, { url: f.url, title: f.title, ...fromKey(f.subject) }))) {
        onClose();
        await reload();
      }
    }}>
      <p className="font-medium text-heading">{!video ? "Video mới" : video.status === "REJECTED" ? "Sửa video" : "Thay video"}</p>
      {video?.status === "APPROVED" && (
        <p className="rounded-lg bg-accent p-3">Video đang hiện sẽ ẩn ngay và bản mới phải chờ duyệt. Nếu đây là video duy nhất, hồ sơ tạm không xuất hiện công khai.</p>
      )}
      <Field label="Môn và cấp của video">
        <NativeSelect required value={keys.includes(f.subject) ? f.subject : ""} onChange={(e) => setF({ ...f, subject: e.target.value })}>
          <option value="">Chọn môn và cấp…</option>
          {keys.map((k) => <option key={k} value={k}>{names.subjectLevel(fromKey(k))}</option>)}
        </NativeSelect>
      </Field>
      <Field label="Tên bài" hint="Ví dụ: Giải phương trình bậc nhất, Toán 8">
        <Input required maxLength={150} value={f.title} onChange={(e) => setF({ ...f, title: e.target.value })} />
      </Field>
      <Field label="Link YouTube" hint="Ví dụ: https://www.youtube.com/watch?v=...">
        <Input type="url" required maxLength={300} pattern="https://(www\.|m\.)?(youtube\.com/watch\?v=|youtu\.be/).+" title="Link YouTube dạng youtube.com/watch?v=... hoặc youtu.be/..." value={f.url} onChange={(e) => setF({ ...f, url: e.target.value })} />
      </Field>
      <ErrorBox error={error} />
      <div className="flex flex-wrap gap-2">
        <Button type="submit" disabled={pending}>{pending ? "Đang gửi…" : video ? "Gửi lại video" : "Gửi video để duyệt"}</Button>
        <Button type="button" variant="ghost" disabled={pending} onClick={onClose}>Hủy</Button>
      </div>
    </form>
  );
}

/** The decision on each subject once the profile was submitted; approved tutors add subjects here. */
export function SubjectResults({ extras, status, names, onAddEvidence, reload }: {
  extras: ProfileExtras; status: ProfileStatus; names: Names; onAddEvidence: () => void; reload: () => Promise<void>;
}) {
  const [subject, setSubject] = useState("");
  const [level, setLevel] = useState("");
  const { pending, error, run } = useAction();
  const request = (subjectCode: string, levelCodes: string[]) => run(async () => {
    try {
      for (const levelCode of levelCodes) await api("/v1/tutors/me/subjects", { method: "POST", body: { subjectCode, levelCode } });
    } finally {
      await reload();
    }
  });
  return (
    <Card>
      <CardHeader><CardTitle>Kết quả duyệt từng môn</CardTitle></CardHeader>
      <CardContent className="grid gap-3 text-sm">
        <p className="text-muted-foreground">Mỗi môn chỉ duyệt một lần ở cấp cao nhất: được duyệt THPT thì dạy được cả các cấp thấp hơn bạn chọn.</p>
        <ul>
          {groupSubjects(extras.subjects).map((g) => (
            <Item key={g.key} status={g.first.status} reason={g.first.rejectReason} actions={g.first.status === "REJECTED" && (
              <>
                <Button type="button" size="sm" variant="outline" onClick={onAddEvidence}>Bổ sung minh chứng</Button>
                {status === "APPROVED" && <Button type="button" size="sm" variant="outline" disabled={pending} onClick={() => request(g.subjectCode, g.levelCodes)}>Gửi lại môn này</Button>}
                {!isLocked(status) && <span className="text-muted-foreground">hoặc bỏ chọn môn này ở bảng bên dưới.</span>}
              </>
            )}>
              <p className="font-medium">{names.subject(g.subjectCode)} · {names.levels(g.levelCodes)}</p>
            </Item>
          ))}
        </ul>
        {status === "APPROVED" && (
          <form className="grid gap-3 border-t pt-3" onSubmit={async (e) => {
            e.preventDefault();
            if (await request(subject, [level])) { setSubject(""); setLevel(""); }
          }}>
            <p className="font-medium text-heading">Thêm môn hoặc cấp mới</p>
            <p className="text-muted-foreground">Môn mới chưa dùng cho tìm kiếm và đặt lịch đến khi được duyệt.</p>
            <div className="grid gap-3 sm:grid-cols-2">
              <Field label="Môn">
                <NativeSelect required value={subject} onChange={(e) => setSubject(e.target.value)}>
                  <option value="">Chọn môn…</option>{names.catalog?.subjects.map((s) => <option key={s.code} value={s.code}>{s.name}</option>)}
                </NativeSelect>
              </Field>
              <Field label="Cấp học">
                <NativeSelect required value={level} onChange={(e) => setLevel(e.target.value)}>
                  <option value="">Chọn cấp…</option>{names.catalog?.levels.map((l) => <option key={l.code} value={l.code}>{l.name}</option>)}
                </NativeSelect>
              </Field>
            </div>
            <Button type="submit" variant="outline" className="w-fit" disabled={pending}>{pending ? "Đang gửi…" : "Gửi môn để duyệt"}</Button>
          </form>
        )}
        <ErrorBox error={error} />
      </CardContent>
    </Card>
  );
}

function DocLink({ href, children }: { href: string; children: React.ReactNode }) {
  return <a href={href} target="_blank" rel="noreferrer" className="max-md:tap inline-flex w-fit items-center gap-1 text-primary hover:underline">{children} <ExternalLink className="size-3.5" aria-hidden /></a>;
}

/** One reviewed item: what it is, its decision, and when it was sent back the reason with the way to fix it. */
function Item({ status, reason, actions, form, children }: {
  status: ReviewStatus; reason: string | null; actions?: React.ReactNode; form?: React.ReactNode; children: React.ReactNode;
}) {
  return (
    <li className="grid gap-2 border-t py-3 first:border-t-0 first:pt-0">
      <div className="flex items-start justify-between gap-2">
        <div className="grid min-w-0 gap-0.5">{children}</div>
        <StatusBadge value={REVIEW_STATUS[status]} />
      </div>
      {status === "REJECTED" && (
        <div className="grid gap-2 rounded-lg border border-destructive/30 bg-destructive/5 px-3 py-2">
          <p><span className="font-medium">Admin yêu cầu sửa:</span> {reason}</p>
          {actions && <div className="flex flex-wrap items-center gap-2">{actions}</div>}
        </div>
      )}
      {status !== "REJECTED" && actions && <div>{actions}</div>}
      {form}
    </li>
  );
}
