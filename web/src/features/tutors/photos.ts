import { upload } from "@/lib/api";

/** Sends a picture; it shows nowhere until the profile content names the id. */
export async function uploadPhoto(kind: "avatar" | "cover", picture: Blob): Promise<string> {
  const body = new FormData();
  body.append("file", picture, "photo.jpg");
  return (await upload<{ id: string }>(`/v1/tutors/me/photos?kind=${kind.toUpperCase()}`, body)).id;
}
