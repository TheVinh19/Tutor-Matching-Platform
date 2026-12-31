type Saved = { fullName: string | null; phone: string | null };
type Basics = { fullName?: string; phone: string; birthDate: string };

/** What the server would refuse in the top of a profile. A name or phone once given can be changed but not taken away. today: "YYYY-MM-DD". */
export function basicsWrong(form: Basics, saved: Saved, today: string): Partial<Record<keyof Basics, string>> {
  const phone = form.phone.trim();
  return {
    ...(saved.fullName && form.fullName !== undefined && !form.fullName.trim() && { fullName: "Hãy nhập họ và tên." }),
    ...(phone ? !/^0\d{9}$/.test(phone) && { phone: "Số điện thoại gồm 10 chữ số, bắt đầu bằng 0." } : saved.phone && { phone: "Hãy nhập số điện thoại." }),
    ...(form.birthDate && (form.birthDate < "1900-01-01" || form.birthDate > today) && { birthDate: "Ngày sinh không hợp lệ." }),
  };
}

/** 1-5, 6-9, 10-12. */
export const levelOfGrade = (grade: number) => (grade <= 5 ? "Tiểu học" : grade <= 9 ? "THCS" : "THPT");
