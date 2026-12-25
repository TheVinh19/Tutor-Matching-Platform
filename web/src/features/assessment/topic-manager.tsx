"use client";
import { useState } from "react";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { Empty, ErrorBox, NativeSelect, StatusBadge, useAction } from "@/components/common";
import { GRADES, TOPIC_STATUS } from "@/config/labels";
import { useLoad } from "@/hooks/use-load";
import { api } from "@/lib/api";
import { topicLabel } from "@/features/assessment/topics";
import { useCatalog } from "@/features/tutors/catalog";
import type { Topic } from "@/types/api";

/** Topic catalogue of one subject and level: add, rename, hide, merge. */
export function TopicManager() {
  const { catalog, error: catalogError } = useCatalog();
  const [chosen, setChosen] = useState({ subject: "", level: "" });
  const subject = chosen.subject || catalog?.subjects[0]?.code || "";
  const level = chosen.level || catalog?.levels[0]?.code || "";
  const { data, error, reload } = useLoad<Topic[]>(subject && level ? `/v1/assessments/admin/topics?${new URLSearchParams({ subject, level })}` : null);
  const [name, setName] = useState("");
  const [grade, setGrade] = useState("");
  const add = useAction();

  return (
    <div className="grid gap-4 text-sm">
      <div className="flex flex-wrap gap-2">
        <NativeSelect aria-label="Môn" className="w-40" value={subject} onChange={(e) => setChosen({ subject: e.target.value, level })}>
          {catalog?.subjects.map((s) => <option key={s.code} value={s.code}>{s.name}</option>)}
        </NativeSelect>
        <NativeSelect aria-label="Cấp" className="w-48" value={level} onChange={(e) => { setChosen({ subject, level: e.target.value }); setGrade(""); }}>
          {catalog?.levels.map((l) => <option key={l.code} value={l.code}>{l.name}</option>)}
        </NativeSelect>
      </div>
      <form className="flex flex-wrap items-end gap-2" onSubmit={async (e) => {
        e.preventDefault();
        if (await add.run(() => api("/v1/assessments/admin/topics", {
          method: "POST", body: { subjectCode: subject, levelCode: level, grade: grade ? Number(grade) : null, name },
        }))) { setName(""); await reload(); }
      }}>
        <div className="grid min-w-56 flex-1 gap-1">
          <Label htmlFor="tp-name">Chủ đề mới</Label>
          <Input id="tp-name" required maxLength={100} placeholder="VD: Phương trình bậc hai" value={name} onChange={(e) => setName(e.target.value)} />
        </div>
        <div className="grid gap-1">
          <Label htmlFor="tp-grade">Lớp</Label>
          <NativeSelect id="tp-grade" className="w-32" value={grade} onChange={(e) => setGrade(e.target.value)}>
            <option value="">Mọi lớp</option>
            {(GRADES[level] ?? []).map((g) => <option key={g} value={g}>Lớp {g}</option>)}
          </NativeSelect>
        </div>
        <Button type="submit" disabled={add.pending || !subject || !level}>Thêm chủ đề</Button>
      </form>
      <ErrorBox error={add.error ?? error ?? catalogError} />
      {!data && !error && !catalogError && <p className="text-muted-foreground">Đang tải…</p>}
      {data?.length === 0 && <Empty>Môn và cấp này chưa có chủ đề nào.</Empty>}
      <ul className="grid gap-2">
        {data?.map((t) => <TopicRow key={t.id} topic={t} all={data} onChanged={reload} />)}
      </ul>
    </div>
  );
}

function TopicRow({ topic: t, all, onChanged }: { topic: Topic; all: Topic[]; onChanged: () => Promise<void> }) {
  const [panel, setPanel] = useState<"" | "rename" | "merge">("");
  const [name, setName] = useState(t.name);
  const [into, setInto] = useState("");
  const act = useAction();
  const save = (path: string, method: "PATCH" | "POST", body: object) =>
    act.run(async () => { await api(`/v1/assessments/admin/topics/${t.id}${path}`, { method, body }); setPanel(""); await onChanged(); });
  const target = all.find((x) => x.id === into);
  const merged = all.find((x) => x.id === t.mergedInto);

  return (
    <li className="grid gap-2 rounded-lg border p-3">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <span className="flex min-w-0 flex-wrap items-center gap-2">
          <span className="font-medium">{topicLabel(t)}</span>
          <span className="text-muted-foreground">{t.questionCount} câu</span>
          <StatusBadge value={TOPIC_STATUS[t.status]} />
          {t.mergedInto && <span className="text-xs text-muted-foreground">Đã gộp vào {merged ? topicLabel(merged) : "chủ đề khác"}</span>}
        </span>
        {!t.mergedInto && (
          <span className="flex flex-wrap gap-1.5">
            <Button size="sm" variant="outline" aria-expanded={panel === "rename"} onClick={() => setPanel(panel === "rename" ? "" : "rename")}>Đổi tên</Button>
            <Button size="sm" variant="outline" disabled={act.pending} onClick={() => save("", "PATCH", { status: t.status === "ACTIVE" ? "HIDDEN" : "ACTIVE" })}>
              {t.status === "ACTIVE" ? "Ẩn" : "Dùng lại"}
            </Button>
            <Button size="sm" variant="outline" aria-expanded={panel === "merge"} onClick={() => setPanel(panel === "merge" ? "" : "merge")}>Gộp</Button>
          </span>
        )}
      </div>
      {panel === "rename" && (
        <form className="flex flex-wrap gap-2" onSubmit={(e) => { e.preventDefault(); void save("", "PATCH", { name }); }}>
          <Input aria-label="Tên mới" required maxLength={100} className="min-w-56 flex-1" value={name} onChange={(e) => setName(e.target.value)} />
          <Button size="sm" className="h-9" type="submit" disabled={act.pending || !name.trim()}>Lưu tên</Button>
        </form>
      )}
      {panel === "merge" && (
        <div className="grid gap-2">
          <div className="flex flex-wrap gap-2">
            <NativeSelect aria-label="Gộp vào chủ đề" className="min-w-56 flex-1" value={into} onChange={(e) => setInto(e.target.value)}>
              <option value="">Chọn chủ đề giữ lại</option>
              {all.filter((x) => x.id !== t.id && x.status === "ACTIVE").map((x) => <option key={x.id} value={x.id}>{topicLabel(x)}</option>)}
            </NativeSelect>
            <Button size="sm" className="h-9" variant="destructive" disabled={act.pending || !target} onClick={() => save("/merge", "POST", { intoId: into })}>Gộp chủ đề</Button>
          </div>
          <p className="text-xs text-muted-foreground">
            Mọi câu hỏi của &ldquo;{t.name}&rdquo; chuyển sang {target ? `“${target.name}”` : "chủ đề được chọn"}. Bài đã giao giữ tên cũ. Không hoàn tác được.
          </p>
        </div>
      )}
      <ErrorBox error={act.error} />
    </li>
  );
}
