package tech.kayys.numou.survey.adapter.rest;

import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.ext.ExceptionMapper;
import jakarta.ws.rs.ext.Provider;
import tech.kayys.numou.survey.domain.DomainException;
import tech.kayys.numou.survey.domain.ErrorCode;

import java.util.List;

@Provider
public class DomainExceptionMapper implements ExceptionMapper<DomainException> {
    @Override
    public Response toResponse(DomainException exception) {
        ErrorCode code = exception.code();
        int status = switch (code) {
            case NOT_FOUND -> 404;
            case FORBIDDEN -> 403;
            case CONFLICT -> 409;
            case VALIDATION_FAILED -> 400;
            case INVALID_STATE -> 409;
            case LIMIT_EXCEEDED -> 429;
            case TIME_LIMIT_EXCEEDED -> 410;
        };
        return Response.status(status)
                .entity(new ErrorResponse(code.name(), exception.getMessage(), exception.details()))
                .build();
    }

    public record ErrorResponse(String code, String message, List<String> details) {}
}
