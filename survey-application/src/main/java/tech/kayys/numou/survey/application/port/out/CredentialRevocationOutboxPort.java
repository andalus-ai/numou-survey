package tech.kayys.numou.survey.application.port.out;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Durable lease/acknowledgement boundary for external credential revocation commands. */
public interface CredentialRevocationOutboxPort {
    List<RevocationCommand> claim(String workerId, int limit, Instant now, Instant leaseUntil);

    boolean markDelivered(UUID outboxId, UUID leaseToken, Instant deliveredAt);

    /** Records a failed attempt; the adapter terminally fails the row at maxAttempts. */
    boolean recordFailure(UUID outboxId, UUID leaseToken, Instant retryAt,
                          String safeError, int maxAttempts, Instant failedAt);

    record RevocationCommand(UUID outboxId, UUID leaseToken, String credentialReference,
                             CredentialPurpose purpose, int attemptCount) {
        public RevocationCommand {
            if (outboxId == null) throw new IllegalArgumentException("outboxId is required");
            if (leaseToken == null) throw new IllegalArgumentException("leaseToken is required");
            if (credentialReference == null || credentialReference.isBlank())
                throw new IllegalArgumentException("credentialReference is required");
            if (purpose == null) throw new IllegalArgumentException("purpose is required");
            if (attemptCount < 1) throw new IllegalArgumentException("attemptCount must be positive");
        }
    }

    enum CredentialPurpose {
        SURVEY_DISTRIBUTION_LINK,
        SURVEY_RESPONDENT_GRANT
    }
}
