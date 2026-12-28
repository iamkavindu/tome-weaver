package dev.iamkavindu.oracle;

import java.net.URI;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/** OpenSearch could not answer in time or at all. The same search may work later. */
class SearchFailedException extends ErrorResponseException {

    private SearchFailedException(HttpStatus status, String type, String title, Throwable cause) {
        super(status, problem(status, type, title), cause);
    }

    static SearchFailedException unavailable(Throwable cause) {
        return new SearchFailedException(
                HttpStatus.SERVICE_UNAVAILABLE, "search-unavailable", "Search is unavailable", cause);
    }

    static SearchFailedException timeout(Throwable cause) {
        return new SearchFailedException(HttpStatus.GATEWAY_TIMEOUT, "search-timeout", "Search took too long", cause);
    }

    private static ProblemDetail problem(HttpStatus status, String type, String title) {
        var problem = ProblemDetail.forStatusAndDetail(status, "The same search can be retried later");
        problem.setType(URI.create("urn:tome-weaver:problem:" + type));
        problem.setTitle(title);
        return problem;
    }
}
