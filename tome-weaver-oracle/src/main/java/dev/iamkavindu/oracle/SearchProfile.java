package dev.iamkavindu.oracle;

import java.util.Map;
import java.util.Set;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.util.Assert;

/** One searchable data type. Invalid profiles throw here, which stops startup. */
record SearchProfile(String index, String idField, Map<String, Field> fields) {

    SearchProfile {
        Assert.hasText(index, "index is required");
        Assert.notEmpty(fields, "fields is required");
        var id = fields.get(idField);
        Assert.isTrue(
                id != null && id.type() == FieldType.KEYWORD && id.sortable(),
                () -> "id-field '" + idField + "' must name a sortable keyword field");
    }

    record Field(
            FieldType type,
            @DefaultValue Set<Operator> operators,
            @DefaultValue("false") boolean sortable,
            @DefaultValue("true") boolean returned) {

        Field {
            Assert.notNull(type, "type is required");
            Assert.isTrue(
                    type.operators.containsAll(operators),
                    () -> type + " fields allow only the operators " + type.operators + ", not " + operators);
            Assert.isTrue(type != FieldType.TEXT || !sortable, "TEXT fields cannot be sortable");
            Assert.isTrue(returned || !sortable, "sortable fields must be returned: cursors contain their values");
        }
    }
}
