package vn.giasu.ai.control;

import org.springframework.stereotype.Component;
import vn.giasu.ai.control.AiClient.Prompt;
import vn.giasu.ai.control.AiClient.Reply;
import vn.giasu.ai.control.AiClient.Stop;

/**
 * Stands in for a provider: no network, no key, no cost. Its answers go through the same checks, limits and log as a real one's.
 * A word in the message shows in a demo how a failure looks: #mock-thieu-cau, #mock-sai-dinh-dang, #mock-qua-gio, #mock-ngoai-pham-vi.
 */
@Component
public class MockAi {
    static final String REPLY = "[Mock] Đây là câu trả lời mẫu. Đặt API key và chọn provider ở màn Cấu hình AI để dùng AI thật.";

    public Reply reply(Prompt p) {
        String asked = p.user();
        if (asked.contains("#mock-qua-gio")) throw new IllegalStateException("[Mock] Quá thời gian chờ");
        String text;
        if (p.schema() == null) text = REPLY;
        else if (asked.contains("#mock-sai-dinh-dang")) text = "{\"questions\": [";
        else if (asked.contains("#mock-ngoai-pham-vi")) text = "{\"refusal\":\"OUT_OF_SCOPE\"}";
        else text = switch (p.step()) {
            case EXAM_PLAN -> MockPlan.write(p.data(), message(asked));
            case QUESTION_GENERATE -> MockQuestions.write(p.data(), asked.contains("#mock-thieu-cau"));
            case EDIT_INTENT -> MockEdit.intent(p.data(), message(asked));
            case QUESTION_EDIT -> MockEdit.changes(p.data(), message(asked), asked.contains("#mock-thieu-cau"));
            case QUESTION_SOLVE -> MockQuestions.solve(p.data());
            case QUESTION_REVIEW -> MockEdit.remarks(p.data());
            case EXAM_ANALYSIS, REPORT -> MockReport.write(p.data());
            case EXPLAIN, PRACTICE_ASK -> MockReport.explain(p.data(), message(asked));
            case MISTAKE_ANALYSE -> MockReport.analyse(p.data());
            case SIMILAR_WRITE -> MockQuestions.similar(p.data(), asked.contains("#mock-thieu-cau"));
            case MATERIAL_WRITE -> MockMaterial.write(p.data(), asked.contains("#mock-thieu-cau"));
            case CHAT -> MockChat.answer(p.data());
            case CHAT_CLASSIFY -> MockChat.classify(message(asked));
            case SUPPORT_REPLY -> MockSupport.reply(p.data());
            case SUPPORT_SUMMARY -> MockSupport.summary(p.data(), message(asked));
            case SUPPORT_TRIAGE -> MockSupport.triage(message(asked));
            case SUPPORT_FAQ -> MockSupport.faq(p.data());
            case TEST -> REPLY;
        };
        // Roughly 4 characters per token, so the usage figures are not empty in a demo.
        int in = Math.ceilDiv(asked.length() + (p.system() == null ? 0 : p.system().length()), 4);
        return new Reply(text, Stop.DONE, "mock", in, Math.ceilDiv(text.length(), 4), null);
    }

    /** The person's own words. */
    private static String message(String prompt) {
        int start = prompt.lastIndexOf("<<<");
        return start < 0 ? "" : prompt.substring(start + 3, prompt.length() - 3);
    }
}
