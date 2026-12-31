"use client";
import { useCallback, useEffect, useRef, useState } from "react";
import { api, ApiError } from "@/lib/api";

/**
 * GETs path on mount (and when path changes); reload() refetches after a mutation. path=null skips. Only the latest request counts.
 * form: still only reads, but by POST, for parameters that must not be in the URL.
 */
export function useLoad<T>(path: string | null, form?: string) {
  const [data, setData] = useState<T | null>(null);
  const [error, setError] = useState<ApiError | null>(null);
  const [loading, setLoading] = useState(path !== null);
  const latest = useRef(0);

  const reload = useCallback(async () => {
    if (path === null) return;
    const request = ++latest.current;
    setLoading(true);
    try {
      const result = await api<T>(path, form === undefined ? undefined : { method: "POST", body: new URLSearchParams(form) });
      if (request !== latest.current) return;
      setData(result);
      setError(null);
    } catch (e) {
      if (request !== latest.current) return;
      setError(e instanceof ApiError ? e : new ApiError(0, "UNKNOWN", "Có lỗi xảy ra"));
    } finally {
      if (request === latest.current) setLoading(false);
    }
  }, [path, form]);

  useEffect(() => {
    void reload();
  }, [reload]);

  return { data, error, loading, reload };
}
