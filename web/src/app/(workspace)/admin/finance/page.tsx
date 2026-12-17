import { FinanceView } from "@/features/admin/finance-view";

/** The filter lives in the URL: a result can be linked to, and "back" returns to it. */
export default async function Page({ searchParams }: { searchParams: Promise<Record<string, string | string[] | undefined>> }) {
  const query = Object.entries(await searchParams).filter((e): e is [string, string] => typeof e[1] === "string" && e[1] !== "");
  return <FinanceView query={Object.fromEntries(query)} />;
}
