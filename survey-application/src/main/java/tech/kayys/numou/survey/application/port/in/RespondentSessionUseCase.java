package tech.kayys.numou.survey.application.port.in;

import tech.kayys.numou.survey.domain.id.ResponseId;
import tech.kayys.numou.survey.domain.id.RespondentGrantId;
import tech.kayys.numou.survey.domain.id.SurveyId;

import java.time.Instant;

/**
 * Public respondent session boundary. Implementations derive all tenant and publication
 * context from a validated respondent grant; callers never supply tenant, survey, or response IDs.
 */
public interface RespondentSessionUseCase {
    SessionStartResult start(StartRespondentSession command);

    record StartRespondentSession(String presentedSecret, String idempotencyKey) {
        public StartRespondentSession {
            if (presentedSecret == null || presentedSecret.isBlank())
                throw new IllegalArgumentException("presentedSecret is required");
            if (idempotencyKey == null || idempotencyKey.isBlank())
                throw new IllegalArgumentException("idempotencyKey is required");
        }
    }

    record SessionStartResult(ResponseId responseId, RespondentGrantId grantId,
                              SurveyId surveyId, int publishedVersion,
                              String schemaFingerprint, Instant startedAt,
                              boolean replayed) {}
}
