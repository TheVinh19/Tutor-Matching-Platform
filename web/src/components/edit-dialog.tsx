"use client";
import { useCallback, useEffect, useId, useRef, useState } from "react";
import { Dialog } from "@base-ui/react/dialog";
import { ErrorBox, useAction } from "@/components/common";
import { Modal } from "@/components/modal";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Textarea } from "@/components/ui/textarea";
import { useDraft } from "@/hooks/use-draft";
import { ApiError } from "@/lib/api";

/** A Modal that asks before it closes on unsaved changes. The content tells it with useUnsaved(setDirty, ...); onClose itself never asks. */
export function GuardedModal({ onClose, children, ...modal }: Omit<React.ComponentProps<typeof Modal>, "children"> & { children: (setDirty: (dirty: boolean) => void) => React.ReactNode }) {
  const [dirty, setDirty] = useState(false);
  const [leaving, setLeaving] = useState(false);
  const from = useRef<Element | null>(null);
  const mark = useCallback((now: boolean) => { setDirty(now); if (!now) setLeaving(false); }, []);
  return (
    <Modal {...modal} onClose={() => {
      if (!dirty) return onClose();
      if (!leaving) from.current = document.activeElement;
      setLeaving(true);
    }}>
      {leaving && (
        <div role="alert" className="mb-4 flex flex-wrap items-center justify-between gap-2 rounded-lg bg-warning-soft px-3 py-2 text-sm text-warning">
          Bạn có thay đổi chưa lưu.
          <div className="flex flex-wrap gap-2">
            <Button size="sm" autoFocus onClick={() => { setLeaving(false); if (from.current instanceof HTMLElement) from.current.focus(); }}>Sửa tiếp</Button>
            <Button size="sm" variant="outline" className="text-heading" onClick={() => { mark(false); onClose(); }}>Bỏ thay đổi</Button>
          </div>
        </div>
      )}
      {children(mark)}
    </Modal>
  );
}

/** Also clears the mark when the content goes away, so the next opening starts clean. */
export function useUnsaved(setDirty: (dirty: boolean) => void, dirty: boolean) {
  useEffect(() => {
    setDirty(dirty);
    return () => setDirty(false);
  }, [setDirty, dirty]);
}

type Errors<T> = Partial<Record<keyof T, string>>;
export type Editing<T> = { form: T; set: (patch: Partial<T>) => void; errors: Errors<T> };

/**
 * A form in a dialog. start: what is saved now; it may change while the dialog is open: fields not touched follow it, and only what differs counts as unsaved.
 * check: what is wrong before anything is sent. save: throws when it fails, and the dialog stays open with what was typed; an error that names
 * a field stands under that field. children: the fields.
 */
export function EditDialog<T extends object>({ title, open, onClose, start, check, save, submit = "Lưu thay đổi", children }: {
  title: string; open: boolean; onClose: () => void; start: T; check?: (form: T) => Errors<T>; save: (form: T) => Promise<unknown>; submit?: string;
  children: (editing: Editing<T>) => React.ReactNode;
}) {
  const form = useRef<HTMLFormElement>(null);
  return (
    <GuardedModal title={title} open={open} onClose={onClose} focusFirst={() => form.current?.querySelector<HTMLElement>("input, select, textarea")}>
      {(setDirty) => <EditForm {...{ ref: form, start, check, save, submit, setDirty, onClose, children }} />}
    </GuardedModal>
  );
}

function EditForm<T extends object>({ ref, start, check, save, submit, setDirty, onClose, children }: Pick<React.ComponentProps<typeof EditDialog<T>>, "start" | "check" | "save" | "submit" | "onClose" | "children"> & {
  ref: React.RefObject<HTMLFormElement | null>; setDirty: (dirty: boolean) => void;
}) {
  const [form, setForm] = useDraft(start);
  const [errors, setErrors] = useState<Errors<T>>({});
  const { pending, error, run } = useAction();
  const dirty = JSON.stringify(form) !== JSON.stringify(start);
  useUnsaved(setDirty, dirty);
  // Each failed attempt makes a new object, so the focus goes to the first wrong field every time.
  useEffect(() => { ref.current?.querySelector<HTMLElement>("[aria-invalid=true]")?.focus(); }, [errors, ref]);

  const send = async () => {
    const wrong = check?.(form) ?? {};
    setErrors(wrong);
    if (Object.values(wrong).some(Boolean)) return;
    const saved = await run(async () => {
      try {
        await save(form);
      } catch (e) {
        if (e instanceof ApiError && e.code === "VALIDATION_FAILED" && Array.isArray(e.details)) {
          const named = (e.details as { field: string; message: string }[]).filter((d) => d.field in form);
          setErrors(Object.fromEntries(named.map((d) => [d.field, d.message])) as Errors<T>);
          // The fields say what is wrong; the box keeps only the sentence around it.
          if (named.length === e.details.length) throw new Error(e.message);
        }
        throw e;
      }
    });
    if (saved) onClose();
  };

  return (
    <form ref={ref} noValidate className="grid gap-4 text-sm" onSubmit={(e) => { e.preventDefault(); void send(); }}>
      {children({ form, set: (patch) => setForm((f) => ({ ...f, ...patch })), errors })}
      <ErrorBox error={error} />
      <div className="sticky -bottom-1 -mb-1 flex justify-end gap-2 border-t bg-white pt-3 pb-1">
        <Dialog.Close render={<Button variant="ghost" />}>Hủy</Dialog.Close>
        <Button type="submit" disabled={pending || !dirty}>{pending ? "Đang lưu…" : submit}</Button>
      </div>
    </form>
  );
}

type Control = { id: string; "aria-invalid": boolean; "aria-describedby": string };

/**
 * One field of an EditDialog: label, control, hint, how much of max is used, and what is wrong with it. Optional unless required.
 * children: another control than a text box, which must take the given props.
 */
export function EditField<T extends object>({ editing: { form, set, errors }, name, label, required, hint, max, multiline, type, children, ...rest }: {
  editing: Editing<T>; name: keyof T & string; label: string; required?: boolean; hint?: string; max?: number; multiline?: boolean;
  children?: (control: Control) => React.ReactNode;
} & Pick<React.ComponentProps<"input">, "type" | "inputMode" | "autoComplete" | "placeholder" | "min"> & { max?: number; last?: string }) {
  const id = useId();
  const error = errors[name];
  const control: Control = { id, "aria-invalid": !!error, "aria-describedby": `${id}-about` };
  const value = String(form[name] ?? "");
  const { last, ...native } = rest;
  const text = { ...control, ...native, required, value, maxLength: max, onChange: (e: React.ChangeEvent<HTMLInputElement | HTMLTextAreaElement>) => set({ [name]: e.target.value } as Partial<T>) };
  return (
    <div className="grid gap-1.5">
      <label htmlFor={id} className="font-medium">
        {label} {required ? <span aria-hidden className="text-destructive">*</span> : <span className="font-normal text-muted-foreground">(tùy chọn)</span>}
      </label>
      {children ? children(control) : multiline ? <Textarea {...text} className="min-h-24" /> : <Input {...text} type={type} max={last} />}
      <div id={`${id}-about`} className="grid gap-1 text-xs text-muted-foreground">
        {error && <p className="text-sm text-destructive">{error}</p>}
        {(hint || max) && <p className="flex justify-between gap-3"><span>{hint}</span>{max && <span className="tabular-nums" aria-hidden>{value.length}/{max}</span>}</p>}
      </div>
    </div>
  );
}
