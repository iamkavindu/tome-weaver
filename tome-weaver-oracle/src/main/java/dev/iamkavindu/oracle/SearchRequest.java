package dev.iamkavindu.oracle;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

record SearchRequest(
        @NotBlank @Schema(description = "The data type to search", example = "orders")
        String profile,

        @Size(max = 50) @Schema(description = "All filters must match")
        List<@NotNull @Valid Filter> filters,

        @Size(max = 500)
        @Schema(description = "Free text. Every word must appear in the text fields", example = "front door")
        String text,

        @Valid @Schema(description = "Default: best match first when text is given, otherwise by ID")
        Sort sort,

        @Min(1)
        @Schema(description = "page * size can be at most 10,000. Cannot be combined with cursor", defaultValue = "1")
        Integer page,

        @Schema(
                description = "The nextCursor of the previous response, to read the next batch with no row limit. "
                        + "Send the same search again with it")
        String cursor,

        @Min(1) @Max(1000) @Schema(defaultValue = "20") Integer size) {

    SearchRequest {
        filters = filters == null ? List.of() : filters;
        size = size == null ? 20 : size;
    }

    record Filter(
            @NotBlank @Schema(example = "status") String field,

            @NotNull Operator operator,

            @NotNull
            @Schema(
                    description = "A list of up to 1,000 values for 'in', otherwise a single value. "
                            + "Dates are ISO 8601 with an offset, such as 2026-01-01T00:00:00Z",
                    example = "PENDING")
            Object value) {}

    record Sort(
            @NotBlank @Schema(example = "createdAt") String field,

            @Schema(defaultValue = "asc") Direction direction) {

        Sort {
            direction = direction == null ? Direction.ASC : direction;
        }
    }

    enum Direction {
        @JsonProperty("asc")
        ASC,
        @JsonProperty("desc")
        DESC
    }
}
