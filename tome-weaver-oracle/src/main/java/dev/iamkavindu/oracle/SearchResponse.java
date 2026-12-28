package dev.iamkavindu.oracle;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import java.util.Map;

record SearchResponse(
        @Schema(description = "Matching rows, with the fields the profile returns")
        List<Map<String, Object>> items,

        @Schema(description = "Exact number of matching rows across all pages")
        long total) {}
