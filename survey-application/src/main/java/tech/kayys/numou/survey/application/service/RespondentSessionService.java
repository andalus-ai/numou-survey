package tech.kayys.numou.survey.application.service;

import tech.kayys.numou.survey.application.port.in.RespondentAccessUseCase;
import tech.kayys.numou.survey.application.port.in.RespondentSessionUseCase;
import tech.kayys.numou.survey.application.port.out.RespondentSessionRepository;
import tech.kayys.numou.survey.application.port.out.ResponseIdGenerator;
import tech.kayys.numou.survey.domain.DomainException;
import tech.kayys.numou.survey.domain.ErrorCode;
import tech.kayys.numou.survey.domain.distribution.RespondentGrantScope;
import tech.kayys.numou.survey.domain.id.ResponseId;
import tech.kayys.numou.survey.domain.response.Response;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;

/**
 * Orchestrates anonymous session start from a validated, resource-bound grant.
 * Tenant and publication context are never accepted from the caller.
 */
public final class RespondentSessionService implements RespondentSessionUseCase {
    private final RespondentAccessUseCase access;
    private final RespondentSessionRepository sessions;
    private final ResponseIdGenerator responseIds;
    private final Clock clock;

    public RespondentSessionService(RespondentAccessUseCase access,
                                    RespondentSessionRepository sessions,
                                    ResponseIdGenerator responseIds,
                                    Clock clock) {
        this.access = Objects.requireNonNull(access, "access");
        this.sessions = Objects.requireNonNull(sessions, "sessions");
        this.responseIds = Objects.requireNonNull(responseIds, "responseIds");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    @Override
    public SessionStartResult start(StartRespondentSession command) {
        Objects.requireNonNull(command, "command");
        RespondentAccessUseCase.ResolvedRespondentGrant grant = access.resolve(command.presentedSecret());
        // Timestamp after credential resolution so expiry is checked at reservation time.
        Instant now = clock.instant();

        if (!now.isBefore(grant.expiresAt()))
            throw new DomainException(ErrorCode.INVALID_STATE, "Respondent grant has expired");
        if (!grant.scopes().contains(RespondentGrantScope.START_SESSION))
            throw new DomainException(ErrorCode.INVALID_STATE, "Respondent grant cannot start a session");

        Response candidate = Response.startForPublication(
                new ResponseId(responseIds.nextId()),
                grant.tenantId(),
                grant.surveyId(),
                grant.publishedVersion(),
                grant.schemaFingerprint(),
                null,
                1,
                now);

        RespondentSessionRepository.ReservationResult reservation = sessions.reserve(
                grant.tenantId(),
                grant.distributionLinkId(),
                grant.grantId(),
                command.idempotencyKey(),
                now,
                candidate);

        Response response = Objects.requireNonNull(reservation.response(), "reserved response");
        if (!response.tenantId().equals(grant.tenantId())
                || !response.surveyId().equals(grant.surveyId())
                || response.publishedVersion() != grant.publishedVersion()
                || !response.schemaFingerprint().filter(grant.schemaFingerprint()::equals).isPresent()) {
            throw new DomainException(ErrorCode.INVALID_STATE,
                    "Reserved respondent session does not match its validated grant");
        }

        return new SessionStartResult(response.id(), grant.grantId(), response.surveyId(),
                response.publishedVersion(), response.schemaFingerprint().orElseThrow(),
                response.startedAt(), !reservation.created());
    }
}
