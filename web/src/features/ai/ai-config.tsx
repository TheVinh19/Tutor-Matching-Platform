"use client";
import { useState } from "react";
import Link from "next/link";
import { CheckCircle2, KeyRound, Send, ShieldCheck } from "lucide-react";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { Textarea } from "@/components/ui/textarea";
import { ErrorBox, NativeSelect, PageTitle, Skeleton, useAction } from "@/components/common";
import { AI_PROVIDER } from "@/config/labels";
import { useLoad } from "@/hooks/use-load";
import { api, fmtDateTime } from "@/lib/api";
import type { AiConfig, AiProvider } from "@/types/api";

type ConfigInput = Pick<AiConfig, "provider" | "model" | "temperature" | "maxTokens" | "dailyLimitPerUser" | "enabled">;
const toInput = ({ provider, model, temperature, maxTokens, dailyLimitPerUser, enabled }: AiConfig): ConfigInput =>
  ({ provider, model, temperature, maxTokens, dailyLimitPerUser, enabled });

const DEFAULT_TEMPERATURE = 0.3;

/** /admin/ai-config: provider, model, temperature, limit, on/off; and a prompt test with the saved settings (P17). */
export function AiConfigPage() {
  const { data, error, reload } = useLoad<AiConfig>("/v1/ai/admin/config");
  // The PUT reply replaces the loaded settings, so saving needs no second request.
  const [saved, setSaved] = useState<AiConfig | null>(null);
  const config = saved ?? data;
  return (
    <>
      <PageTitle title="Cấu hình AI" description="Đổi provider, model, nhiệt độ, hạn mức hoặc tắt AI. Có hiệu lực ngay cho lần gọi tiếp theo, không cần triển khai lại." />
      <ErrorBox error={error} onRetry={() => void reload()} />
      {!config && !error && <div role="status"><span className="sr-only">Đang tải</span><Skeleton className="h-80 w-full" /></div>}
      {config && (
        <div className="grid items-start gap-4 lg:grid-cols-[minmax(0,1.25fr)_minmax(0,1fr)]">
          <ConfigForm config={config} onSaved={setSaved} />
          <TestPrompt enabled={config.enabled} />
        </div>
      )}
    </>
  );
}

function ConfigForm({ config, onSaved }: { config: AiConfig; onSaved: (c: AiConfig) => void }) {
  const [form, setForm] = useState(() => toInput(config));
  const [done, setDone] = useState(false);
  const act = useAction();
  const set = <K extends keyof ConfigInput>(key: K, value: ConfigInput[K]) => { setDone(false); setForm((f) => ({ ...f, [key]: value })); };
  const option = config.providers.find((p) => p.provider === form.provider);
  const dirty = JSON.stringify(form) !== JSON.stringify(toInput(config));

  return (
    <Card>
      <CardHeader className="border-b">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <CardTitle className="flex items-center gap-2"><ShieldCheck className="size-4 text-primary" aria-hidden />Cấu hình đang dùng</CardTitle>
          <span className="text-xs text-muted-foreground">Cập nhật {fmtDateTime(config.updatedAt)}{!config.updatedBy && " (tạo từ biến môi trường)"}</span>
        </div>
      </CardHeader>
      <CardContent>
        <form className="grid gap-4 text-sm" onSubmit={(e) => {
          e.preventDefault();
          void act.run(async () => {
            const next = await api<AiConfig>("/v1/ai/admin/config", { method: "PUT", body: form });
            setForm(toInput(next));
            onSaved(next);
            setDone(true);
          });
        }}>
          <label className="flex cursor-pointer items-center gap-3 rounded-xl border p-3">
            <input type="checkbox" role="switch" checked={form.enabled} onChange={(e) => set("enabled", e.target.checked)}
              className="relative h-6 w-11 shrink-0 cursor-pointer appearance-none rounded-full bg-input transition-colors after:absolute after:top-[3px] after:left-[3px] after:size-[18px] after:rounded-full after:bg-white after:transition-transform checked:bg-success checked:after:translate-x-5 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-ring motion-reduce:transition-none motion-reduce:after:transition-none" />
            <span>
              <strong className="block text-heading">{form.enabled ? "AI đang bật" : "AI đang tắt"}</strong>
              <span className="block text-xs text-muted-foreground">{form.enabled ? "Mọi tính năng AI gọi mô hình theo cấu hình dưới đây." : "Mọi tính năng AI báo “AI đang tạm tắt”, không gọi mô hình."}</span>
            </span>
          </label>

          <div className="grid items-start gap-4 sm:grid-cols-2">
            <div className="grid gap-1.5">
              <Label htmlFor="ai-provider">Provider</Label>
              <NativeSelect id="ai-provider" value={form.provider} onChange={(e) => {
                // A model name and a temperature belong to one provider, so switching falls back to the new provider's defaults.
                const provider = e.target.value as AiProvider;
                const { model, temperature } = provider === config.provider ? config : { model: "", temperature: null };
                setDone(false);
                setForm((f) => ({ ...f, provider, model, temperature }));
              }}>
                {config.providers.map((p) => <option key={p.provider} value={p.provider}>{AI_PROVIDER[p.provider]}</option>)}
              </NativeSelect>
              {option && !option.keyConfigured && (
                <p className="flex items-start gap-1.5 text-xs font-medium text-warning">
                  <KeyRound className="mt-0.5 size-3.5 shrink-0" aria-hidden />
                  Chưa có API key cho {AI_PROVIDER[form.provider]} trong biến môi trường: mọi lần gọi sẽ lỗi, trợ lý trả nguyên văn quy định/FAQ.
                </p>
              )}
            </div>
            <div className="grid gap-1.5">
              <Label htmlFor="ai-model">Model</Label>
              <Input id="ai-model" value={form.model} maxLength={100} placeholder={option?.defaultModel} aria-describedby="ai-model-hint" onChange={(e) => set("model", e.target.value)} />
              <p id="ai-model-hint" className="text-xs text-muted-foreground">Để trống thì dùng {option?.defaultModel}.</p>
            </div>
          </div>

          <div className="grid gap-1.5">
            <Label htmlFor="ai-temp">Nhiệt độ: {form.temperature === null ? "mô hình tự chọn" : form.temperature.toFixed(2)}</Label>
            <label className="flex w-fit items-center gap-2 py-1.5">
              <input type="checkbox" className="size-4 accent-primary" checked={form.temperature === null}
                onChange={(e) => set("temperature", e.target.checked ? null : config.temperature ?? DEFAULT_TEMPERATURE)} />
              Để mô hình tự chọn
            </label>
            <input id="ai-temp" type="range" min={0} max={2} step={0.05} className="accent-primary disabled:opacity-50" disabled={form.temperature === null}
              value={form.temperature ?? DEFAULT_TEMPERATURE} aria-describedby="ai-temp-hint" onChange={(e) => set("temperature", Number(e.target.value))} />
            <p id="ai-temp-hint" className="text-xs text-muted-foreground">
              {form.provider === "CLAUDE" ? "Claude không nhận nhiệt độ nên giá trị này không được gửi."
                : "Thấp: trả lời ổn định, sát quy định. Cao: đa dạng hơn. Một số mô hình mới chỉ nhận giá trị của chính nó và báo lỗi với số khác."}
            </p>
          </div>

          <div className="grid items-start gap-4 sm:grid-cols-2">
            <div className="grid gap-1.5">
              <Label htmlFor="ai-tokens">Số token tối đa mỗi câu trả lời</Label>
              <Input id="ai-tokens" type="number" required min={1} max={8192} value={form.maxTokens || ""} aria-describedby="ai-tokens-hint" onChange={(e) => set("maxTokens", Number(e.target.value))} />
              <p id="ai-tokens-hint" className="text-xs text-muted-foreground">Dùng cho hỏi đáp và thử prompt. Các chức năng khác có mức riêng.</p>
            </div>
            <div className="grid gap-1.5">
              <Label htmlFor="ai-limit">Hạn mức mỗi tài khoản (lượt/ngày)</Label>
              <Input id="ai-limit" type="number" required min={1} max={10000} value={form.dailyLimitPerUser || ""} aria-describedby="ai-limit-hint"
                onChange={(e) => set("dailyLimitPerUser", Number(e.target.value))} />
              <p id="ai-limit-hint" className="text-xs text-muted-foreground">Tính chung mọi chức năng AI. 1 lượt = 1 thao tác của người dùng.</p>
            </div>
          </div>

          <ErrorBox error={act.error} />
          {done && !dirty && <p role="status" className="flex items-center gap-1.5 font-medium text-success"><CheckCircle2 className="size-4" aria-hidden />Đã lưu. Lần gọi AI tiếp theo dùng cấu hình mới.</p>}
          <div className="flex flex-wrap gap-2">
            <Button type="submit" disabled={act.pending || !dirty}>{act.pending ? "Đang lưu…" : "Lưu cấu hình"}</Button>
            <Button type="button" variant="outline" disabled={act.pending || !dirty} onClick={() => { setDone(false); setForm(toInput(config)); }}>Hoàn tác</Button>
          </div>
        </form>
      </CardContent>
    </Card>
  );
}

const SAMPLE = "Tôi là phụ huynh bé An, email a@b.com, số 0912345678. Gợi ý giúp tôi cách ôn Toán lớp 9 trước kỳ thi vào lớp 10.";

function TestPrompt({ enabled }: { enabled: boolean }) {
  const [prompt, setPrompt] = useState(SAMPLE);
  const [result, setResult] = useState<{ maskedPrompt: string; response: string } | null>(null);
  const act = useAction();
  return (
    <Card>
      <CardHeader className="border-b">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <CardTitle className="flex items-center gap-2"><Send className="size-4 text-primary" aria-hidden />Thử prompt</CardTitle>
          <Link href="/admin/ai-logs" className="text-sm font-medium text-primary hover:underline">Xem nhật ký</Link>
        </div>
      </CardHeader>
      <CardContent className="grid gap-3 text-sm">
        <p className="text-muted-foreground">
          Gọi AI với cấu hình <strong>đã lưu</strong>, như mọi tính năng: che dữ liệu cá nhân, tính lượt của bạn và ghi nhật ký (Thử prompt).
          {!enabled && " AI đang tắt nên sẽ nhận câu báo tạm tắt."}
        </p>
        <Textarea aria-label="Prompt thử" rows={5} maxLength={4000} value={prompt} onChange={(e) => setPrompt(e.target.value)} />
        <Button className="w-fit" disabled={act.pending || !prompt.trim()} onClick={() => {
          setResult(null);
          void act.run(async () => setResult(await api("/v1/ai/admin/config/test-prompt", { method: "POST", body: { prompt: prompt.trim() } })));
        }}>
          <Send aria-hidden />{act.pending ? "Đang gọi…" : "Gửi thử"}
        </Button>
        <ErrorBox error={act.error} />
        {result && (
          <dl className="grid gap-1" role="status">
            <dt className="text-xs font-semibold text-muted-foreground">Prompt đã gửi mô hình (đã che)</dt>
            <dd className="rounded-lg bg-muted p-3 break-words whitespace-pre-wrap">{result.maskedPrompt}</dd>
            <dt className="mt-2 text-xs font-semibold text-muted-foreground">Phản hồi</dt>
            <dd className="rounded-lg bg-muted p-3 break-words whitespace-pre-wrap">{result.response}</dd>
          </dl>
        )}
      </CardContent>
    </Card>
  );
}
