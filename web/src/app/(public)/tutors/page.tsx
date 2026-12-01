import { TutorSearchPage } from "@/features/tutors/search-page";
import { filtersFromParams } from "@/features/tutors/search-params";

export const metadata = { title: "Tìm gia sư · Lumi" };

export default async function Page({ searchParams }: { searchParams: Promise<Record<string, string | string[] | undefined>> }) {
  const initial = filtersFromParams(await searchParams);
  // Next keeps the page mounted when only the query changes; the key resets the filter state to the new URL.
  return <div className="mx-auto max-w-6xl px-4 py-8"><TutorSearchPage key={JSON.stringify(initial)} initial={initial} /></div>;
}
