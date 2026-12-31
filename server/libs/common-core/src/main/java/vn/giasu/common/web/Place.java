package vn.giasu.common.web;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Where someone studies in person, as it is sent and shown. The pin is what counts, the words are only read (MAP03). The bounds are the part
 * of the country Lumi works in: the mainland and the islands near it. It is a home address: never in a log, an event, a notification or a URL.
 */
public record Place(@NotBlank @Size(max = 200) String line, @Size(max = 300) String detail, @NotBlank @Size(max = 100) String ward,
                    @NotBlank @Size(max = 100) String province, @NotNull @DecimalMin("8") @DecimalMax("23.5") Double lat,
                    @NotNull @DecimalMin("102") @DecimalMax("109.6") Double lng) {
    public Place {
        line = strip(line);
        detail = detail == null ? "" : detail.strip();
        ward = strip(ward);
        province = strip(province);
    }

    /** Nothing of it, for whoever prints a request. */
    @Override
    public String toString() { return "Place[hidden]"; }

    private static String strip(String text) { return text == null ? null : text.strip(); }
}
