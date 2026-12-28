package dev.iamkavindu.oracle;

import java.net.URI;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/** A valid search that OpenSearch did not answer. */
class SearchFailedException extends ErrorResponseException {

    private static final String RETRY = "The same search can be retried later";

    private SearchFailedException(HttpStatus status, String type, String title, String detail, Throwable cause) {
        super(status, problem(status, type, title, detail), cause);
    }

    static SearchFailedException unavailable(Throwable cause) {
        return new SearchFailedException(
                HttpStatus.SERVICE_UNAVAILABLE, "search-unavailable", "Search is unavailable", RETRY, cause);
    }

    static SearchFailedException timeout(Throwable cause) {
        return new SearchFailedException(
                HttpStatus.GATEWAY_TIMEOUT, "search-timeout", "Search took too long", RETRY, cause);
    }

    static SearchFailedException failed(Throwable cause) {
        return new SearchFailedException(
                HttpStatus.INTERNAL_SERVER_ERROR,
                "search-failed",
                "Search failed",
                "Retrying will not help; see the oracle log and health check",
                cause);
    }

    private static ProblemDetail problem(HttpStatus status, String type, String title, String detail) {
        var problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setType(URI.create("urn:tome-weaver:problem:" + type));
        problem.setTitle(title);
        return problem;
    }
}
