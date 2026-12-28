package dev.iamkavindu.oracle;

/** The search breaks a rule of its profile. The field is a path into the request, such as filters[0].value. */
class InvalidSearchException extends RuntimeException {

    final String field;

    InvalidSearchException(String field, String message) {
        super(message);
        this.field = field;
    }
}
