import { TutorSearchPage } from "@/features/tutors/search-page";
import { filtersFromParams } from "@/features/tutors/search-params";

export const metadata = { title: "Tìm gia sư · Lumi" };

export default async function Page({ searchParams }: { searchParams: Promise<Record<string, string | string[] | undefined>> }) {
  return <div className="mx-auto max-w-6xl px-4 py-8"><TutorSearchPage initial={filtersFromParams(await searchParams)} /></div>;
}
