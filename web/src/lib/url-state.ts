/** The search of a page after one filter changed; the other parameters stay. A filter at its default is left out, so the plain address keeps working. */
export function withParam(search: string, key: string, value: string, fallback: string): string {
  const next = new URLSearchParams(search);
  if (value === fallback) next.delete(key);
  else next.set(key, value);
  const text = next.toString();
  return text ? `?${text}` : "";
}

export const isUuid = (v: string) => /^[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}$/i.test(v);
