package dev.iamkavindu.oracle;

import com.fasterxml.jackson.annotation.JsonValue;
import java.util.Locale;

enum Operator {
    EQ,
    IN,
    PREFIX,
    GT,
    GTE,
    LT,
    LTE;

    @JsonValue
    @Override
    public String toString() {
        return name().toLowerCase(Locale.ROOT);
    }
}
