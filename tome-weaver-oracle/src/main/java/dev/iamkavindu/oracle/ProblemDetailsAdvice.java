package dev.iamkavindu.oracle;

import java.net.URI;
import java.util.List;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;
import tools.jackson.databind.DatabindException;

/** Reports every invalid search in the same RFC 9457 shape. */
@RestControllerAdvice
class ProblemDetailsAdvice extends ResponseEntityExceptionHandler {

    record FieldProblem(String field, String message) {}

    /** Only describes the response in the OpenAPI spec; springdoc cannot see properties added to a ProblemDetail. */
    record InvalidSearchProblem(URI type, String title, int status, String detail, List<FieldProblem> errors) {}

    @ExceptionHandler
    ProblemDetail handle(InvalidSearchException e) {
        return invalidSearch(List.of(new FieldProblem(e.field, e.getMessage())));
    }

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(
            MethodArgumentNotValidException e, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        var errors = e.getFieldErrors().stream()
                .map(error -> new FieldProblem(error.getField(), error.getDefaultMessage()))
                .toList();
        return handleExceptionInternal(e, invalidSearch(errors), headers, status, request);
    }

    @Override
    protected ResponseEntity<Object> handleHttpMessageNotReadable(
            HttpMessageNotReadableException e, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        // Jackson's own message names Java classes, so only the path is passed on.
        var error = e.getCause() instanceof DatabindException cause
                        && !cause.getPath().isEmpty()
                ? new FieldProblem(path(cause), "is unknown or has an invalid value")
                : new FieldProblem("", "the request body is not valid JSON");
        return handleExceptionInternal(e, invalidSearch(List.of(error)), headers, status, request);
    }

    private static String path(DatabindException e) {
        var path = new StringBuilder();
        for (var step : e.getPath()) {
            if (step.getPropertyName() == null) {
                path.append('[').append(step.getIndex()).append(']');
            } else {
                path.append(path.isEmpty() ? "" : ".").append(step.getPropertyName());
            }
        }
        return path.toString();
    }

    private static ProblemDetail invalidSearch(List<FieldProblem> errors) {
        var problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "The search request is not valid");
        problem.setType(URI.create("urn:tome-weaver:problem:invalid-search"));
        problem.setTitle("Invalid search");
        problem.setProperty("errors", errors);
        return problem;
    }
}
