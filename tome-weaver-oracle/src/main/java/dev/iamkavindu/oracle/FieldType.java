package dev.iamkavindu.oracle;

import static dev.iamkavindu.oracle.Operator.EQ;
import static dev.iamkavindu.oracle.Operator.GT;
import static dev.iamkavindu.oracle.Operator.GTE;
import static dev.iamkavindu.oracle.Operator.IN;
import static dev.iamkavindu.oracle.Operator.LT;
import static dev.iamkavindu.oracle.Operator.LTE;
import static dev.iamkavindu.oracle.Operator.PREFIX;

import java.util.Set;

enum FieldType {
    KEYWORD(EQ, IN, PREFIX),
    /** Searched only by the free-text query, so it takes no operators. */
    TEXT,
    DATE(EQ, IN, GT, GTE, LT, LTE),
    INTEGER(EQ, IN, GT, GTE, LT, LTE),
    DECIMAL(EQ, IN, GT, GTE, LT, LTE),
    BOOLEAN(EQ);

    final Set<Operator> operators;

    FieldType(Operator... operators) {
        this.operators = Set.of(operators);
    }
}
