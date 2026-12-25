package vn.giasu.ai.control;

import java.text.Normalizer;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** The mock provider as the assistant: the first source answers in its own words, and a word of the platform tells what is in scope. */
final class MockChat {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    /** Without diacritics, whole words. */
    private static final Pattern PLATFORM = Pattern.compile("\\b(gia su|hoc vien|hoc phi|buoi hoc|ky hoc|lich hoc|lich day|lich ranh|hoc thu|hoc bu|day thu|dat lich|dat hoc|"
            + "tai khoan|mat khau|dang nhap|dang ky|dang xuat|xac minh|email|thong bao|ho so|bang cap|cskh|ho tro|phieu|thanh toan|hoa don|hoan tien|chuyen khoan|"
            + "vi dien tu|the ngan hang|khuyen mai|ma giam gia|uu dai|lumi|ung dung|app|trang web|website|he thong|nen tang|bai kiem tra|bang diem|lop hoc|phu huynh|"
            + "danh gia|nhan xet|hop dong|chung chi)\\b");

    private MockChat() {}

    static String answer(JsonNode data) {
        JsonNode first = data.path("sources").path(0);
        return JSON.writeValueAsString(Map.of("refusal", "NONE", "answer", first.path("text").asString(""), "sources", List.of(first.path("ref").asString(""))));
    }

    static String classify(String question) {
        String plain = Normalizer.normalize(question.toLowerCase().replace('đ', 'd'), Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        return JSON.writeValueAsString(Map.of("refusal", "NONE", "scope", PLATFORM.matcher(plain).find() ? "PLATFORM" : "OTHER"));
    }
}
