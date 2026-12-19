package tech.kayys.numou.survey.application.service;

import tech.kayys.numou.survey.application.port.out.CredentialMaterialPort;
import tech.kayys.numou.survey.application.port.out.CredentialRevocationOutboxPort;
import tech.kayys.numou.survey.application.port.out.CredentialRevocationOutboxPort.CredentialPurpose;
import tech.kayys.numou.survey.application.port.out.CredentialRevocationOutboxPort.RevocationCommand;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * At-least-once dispatcher. The Security credential provider must make revoke idempotent:
 * a process can crash after remote success but before the local delivered acknowledgement.
 */
public final class CredentialRevocationOutboxDispatcher {
    private static final int MAX_ERROR_LENGTH = 1800;

    private final CredentialRevocationOutboxPort outbox;
    private final CredentialMaterialPort credentials;
    private final int maxAttempts;
    private final Duration baseBackoff;
    private final Duration maxBackoff;

    public CredentialRevocationOutboxDispatcher(CredentialRevocationOutboxPort outbox,
                                                CredentialMaterialPort credentials,
                                                int maxAttempts, Duration baseBackoff,
                                                Duration maxBackoff) {
        this.outbox = Objects.requireNonNull(outbox, "outbox");
        this.credentials = Objects.requireNonNull(credentials, "credentials");
        if (maxAttempts < 1) throw new IllegalArgumentException("maxAttempts must be positive");
        if (baseBackoff == null || baseBackoff.isNegative() || baseBackoff.isZero())
            throw new IllegalArgumentException("baseBackoff must be positive");
        if (maxBackoff == null || maxBackoff.compareTo(baseBackoff) < 0)
            throw new IllegalArgumentException("maxBackoff must be >= baseBackoff");
        this.maxAttempts = maxAttempts;
        this.baseBackoff = baseBackoff;
        this.maxBackoff = maxBackoff;
    }

    public DispatchResult dispatch(String workerId, int batchSize, Instant now, Duration leaseDuration) {
        if (workerId == null || workerId.isBlank()) throw new IllegalArgumentException("workerId is required");
        if (batchSize < 1 || batchSize > 500) throw new IllegalArgumentException("batchSize must be 1..500");
        Objects.requireNonNull(now, "now");
        if (leaseDuration == null || leaseDuration.isNegative() || leaseDuration.isZero())
            throw new IllegalArgumentException("leaseDuration must be positive");

        var commands = outbox.claim(workerId, batchSize, now, now.plus(leaseDuration));
        int delivered = 0;
        int retriedOrFailed = 0;
        for (RevocationCommand command : commands) {
            try {
                credentials.revoke(command.credentialReference(), toSecurityPurpose(command.purpose()));
                if (outbox.markDelivered(command.outboxId(), command.leaseToken(), now)) delivered++;
            } catch (RuntimeException failure) {
                // Exception messages may contain provider payloads or secrets; persist only the type.
                String message = failure.getClass().getSimpleName() + ": credential revocation failed";
                if (message.length() > MAX_ERROR_LENGTH) message = message.substring(0, MAX_ERROR_LENGTH);
                Instant retryAt = now.plus(backoff(command.attemptCount()));
                outbox.recordFailure(command.outboxId(), command.leaseToken(), retryAt, message, maxAttempts, now);
                retriedOrFailed++;
            }
        }
        return new DispatchResult(commands.size(), delivered, retriedOrFailed);
    }

    private CredentialMaterialPort.CredentialPurpose toSecurityPurpose(CredentialPurpose purpose) {
        return switch (purpose) {
            case SURVEY_DISTRIBUTION_LINK ->
                    CredentialMaterialPort.CredentialPurpose.SURVEY_DISTRIBUTION_LINK;
            case SURVEY_RESPONDENT_GRANT ->
                    CredentialMaterialPort.CredentialPurpose.SURVEY_RESPONDENT_GRANT;
        };
    }

    private Duration backoff(int attempt) {
        long multiplier = 1L << Math.min(Math.max(attempt - 1, 0), 30);
        try {
            Duration candidate = baseBackoff.multipliedBy(multiplier);
            return candidate.compareTo(maxBackoff) > 0 ? maxBackoff : candidate;
        } catch (ArithmeticException overflow) {
            return maxBackoff;
        }
    }

    public record DispatchResult(int claimed, int delivered, int failedOrRescheduled) {}
}
