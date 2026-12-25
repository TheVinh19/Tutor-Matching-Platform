# Cách gọi ba provider AI

Ngày: 2026-12-25. Nguồn: tài liệu chính thức của từng provider, đọc cùng ngày. Dùng cho `RoutingAiClient` của ai-service.

**Chưa thử với khóa thật.** Máy phát triển không có khóa nào (`AI_OPENAI_API_KEY`, `AI_GEMINI_API_KEY`, `AI_CLAUDE_API_KEY` đều trống), nên cả ba provider mới được kiểm tra bằng máy chủ giả trong `RoutingAiClientTest`. Khi có khóa, thử theo mục cuối trước khi mở cho người dùng.

## Tên trường

| | OpenAI | Google Gemini | Anthropic Claude |
|---|---|---|---|
| Đường gọi | `POST /v1/chat/completions` | `POST /v1beta/models/{model}:generateContent` | `POST /v1/messages`, `anthropic-version: 2023-06-01` |
| Chỉ dẫn hệ thống | `messages[]` với `role: system` | `system_instruction.parts[].text` | `system` |
| Giới hạn đầu ra | `max_completion_tokens` (`max_tokens` đã lỗi thời) | `generationConfig.maxOutputTokens` | `max_tokens` |
| Schema | `response_format: {type: json_schema, json_schema: {name, strict: true, schema}}` | `generationConfig.responseFormat.text: {mimeType: APPLICATION_JSON, schema}` | `output_config.format: {type: json_schema, schema}` |
| Mức suy nghĩ | `reasoning_effort: low` | `generationConfig.thinkingConfig.thinkingLevel: low` | `output_config.effort: low` |
| Nhiệt độ | `temperature`, model có suy nghĩ có thể từ chối | `temperature`, model mới bỏ qua | Không gửi: model hiện tại trả 400 |
| Lý do dừng khi xong | `finish_reason: stop` | `finishReason: STOP` | `stop_reason: end_turn` |
| Bị cắt vì hết token | `length` | `MAX_TOKENS` | `max_tokens` |
| Từ chối | `message.refusal`, `content_filter` | `promptFeedback.blockReason`, `SAFETY`, `PROHIBITED_CONTENT`… | `refusal` |
| Văn bản trả lời | `message.content` | các `parts[].text` không có `thought: true` | khối `type: text`; khối `thinking` đứng trước |
| Token suy nghĩ | `completion_tokens_details.reasoning_tokens`, đã nằm trong `completion_tokens` | `thoughtsTokenCount`, **không** nằm trong `candidatesTokenCount` | Nằm trong `output_tokens`, không có số riêng |

Token suy nghĩ tính vào giới hạn đầu ra và vào tiền ở cả ba provider. `ai_logs.tokens_out` vì vậy luôn gồm cả token suy nghĩ; với Gemini phải cộng hai số.

## Schema dùng chung được

Ba provider nhận ba tập con khác nhau của JSON Schema, nên schema của Lumi chỉ dùng phần chung:

- Mọi đối tượng có `additionalProperties: false` và liệt kê đủ trường trong `required`.
- Không dùng `minItems`, `maxItems`, `minLength`, `maxLength`: Claude từ chối, Gemini bỏ qua. Số phương án và độ dài do backend kiểm tra.
- Không dùng `null` trong `enum`. Trường `refusal` là chuỗi `NONE` hoặc `OUT_OF_SCOPE` thay cho `null`.

Schema chỉ bảo đảm hình thức. Giá trị vẫn phải qua `QuestionCheck`.

## Model mặc định

| Provider | Model | Tình trạng |
|---|---|---|
| OpenAI | `gpt-6-luna` | Thay `gpt-4o-mini`, model này ngừng ngày 2027-01-14 và OpenAI chỉ định `gpt-6-luna` thay thế. 0,10 USD vào, 0,50 USD ra cho 1 triệu token |
| Gemini | `gemini-flash-latest` | Giữ. Tên này trỏ tới bản Flash mới nhất và có thể đổi sau thông báo 2 tuần, nên giá cũng đổi theo |
| Claude | `claude-haiku-5-5` | Giữ. 0,10 USD vào, 0,50 USD ra cho 1 triệu token, với prompt tới 100.000 token |

Model đời cũ (`gpt-4…`, `gemini-2…`, `claude-haiku-4-5`, `claude-sonnet-4-5`) không nhận trường mức suy nghĩ nên code không gửi trường này cho chúng.

## Khi có khóa thật

Chỉ dùng tài khoản của người từ 18 tuổi và dữ liệu giả.

1. Đặt khóa vào `.env`, chạy lại ai-service, chọn provider ở `/admin/ai-config`.
2. Bấm "Thử prompt": phải có câu trả lời, nhật ký ghi `OK` và đủ token vào, token ra.
3. Tạo một đề 10 câu. Kiểm tra nhật ký: số lần gọi, thời gian, token, có dòng `INVALID` hay không.
4. Ghi số đo vào file này và chỉnh hạn mức, `max_output_tokens`, thời gian chờ nếu cần.

## Nguồn

- OpenAI: [Structured outputs](https://developers.openai.com/api/docs/guides/structured-outputs), [Chat Completions](https://developers.openai.com/api/reference/resources/chat/subresources/completions/methods/create), [model ngừng hoạt động](https://developers.openai.com/api/docs/deprecations), [gpt-6-luna](https://developers.openai.com/api/docs/models/gpt-6-luna).
- Gemini (trang có cả hai API, thêm `?generate-content=true` để xem đúng API đang dùng): [generateContent](https://aistudio.google.com/api-reference/generate-content), [đầu ra có cấu trúc](https://aistudio.google.com/docs/structured-output.md?generate-content=true), [mức suy nghĩ](https://aistudio.google.com/docs/thinking.md?generate-content=true), [model ngừng hoạt động](https://aistudio.google.com/docs/deprecations), [giá](https://aistudio.google.com/docs/pricing). Google gọi `generateContent` là API cũ và khuyên dùng Interactions API cho dự án mới; hiện chưa có ngày ngừng.
- Claude: [Messages API](https://platform.claude.com/docs/en/api/messages), [đầu ra có cấu trúc](https://platform.claude.com/docs/en/build-with-claude/structured-outputs).
