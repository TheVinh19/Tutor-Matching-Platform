/** For searching: "Trần Thị Bình" and "tran thi binh" are the same. */
export const plain = (text: string) => text.normalize("NFD").replace(/\p{M}/gu, "").replace(/đ/gi, "d").toLowerCase();
